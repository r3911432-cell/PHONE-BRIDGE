
package com.phonebridge;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.util.Base64;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class FileTransferManager {

    public static final long MAX_FILE_SIZE =
        20L * 1024 * 1024;

    private static final int CHUNK_SIZE = 1800;
    private static final long APPROVAL_TIMEOUT_MS = 60000;

    public interface Transport {
        boolean sendMessage(String type, JSONObject data);
    }

    public interface Listener {

        void onIncomingFileOffer(
            String id,
            String name,
            long size,
            String mimeType
        );

        void onProgress(
            String id,
            long transferred,
            long total,
            boolean sending
        );

        void onCompleted(
            String id,
            String name,
            boolean sending
        );

        void onError(String message);
    }

    private final Context context;
    private final ContentResolver resolver;
    private final Transport transport;
    private final Listener listener;

    private final ExecutorService executor =
        Executors.newSingleThreadExecutor();

    private final Object lock = new Object();

    private String outgoingId;
    private int outgoingDecision = 0;

    private String incomingId;
    private String incomingName;

    private long incomingExpectedSize;
    private long incomingReceivedSize;

    private int incomingSequence;

    private String incomingExpectedHash;
    private MessageDigest incomingDigest;

    private OutputStream incomingOutput;

    private boolean closed = false;

    public FileTransferManager(
        Context context,
        Transport transport,
        Listener listener
    ) {

        if (context == null ||
            transport == null ||
            listener == null) {

            throw new IllegalArgumentException(
                "Invalid FileTransferManager configuration"
            );
        }

        this.context = context.getApplicationContext();
        this.resolver = this.context.getContentResolver();
        this.transport = transport;
        this.listener = listener;
    }

    // --------------------------------------------------
    // Outgoing file
    // --------------------------------------------------

    public void sendFile(Uri uri) {

        if (uri == null) {

            listener.onError(
                "No file selected"
            );

            return;
        }

        synchronized (lock) {

            if (closed) {
                listener.onError(
                    "File transfer manager is closed"
                );
                return;
            }

            if (outgoingId != null) {
                listener.onError(
                    "Another outgoing transfer is active"
                );
                return;
            }
        }

        executor.execute(() -> sendFileInternal(uri));
    }

    private void sendFileInternal(Uri uri) {

        String id = UUID.randomUUID()
            .toString()
            .replace("-", "");

        try {

            String name = getDisplayName(uri);
            long size = getFileSize(uri);

            if (name == null || name.trim().isEmpty()) {
                throw new Exception("Invalid file name");
            }

            if (name.length() > 255) {
                throw new Exception("File name is too long");
            }

            if (size <= 0 || size > MAX_FILE_SIZE) {
                throw new Exception(
                    "File must be between 1 byte and 20 MB"
                );
            }

            String mimeType = resolver.getType(uri);

            if (mimeType == null ||
                mimeType.length() > 127) {

                mimeType = "application/octet-stream";
            }

            String hash = calculateSha256(uri);

            synchronized (lock) {

                if (closed) {
                    return;
                }

                outgoingId = id;
                outgoingDecision = 0;
            }

            JSONObject offer = new JSONObject();

            offer.put("id", id);
            offer.put("name", name);
            offer.put("size", size);
            offer.put("mime", mimeType);
            offer.put("sha256", hash);

            if (!transport.sendMessage(
                    "FILE_OFFER",
                    offer
            )) {

                throw new Exception(
                    "Could not send file offer"
                );
            }

            // Wait for explicit receiver approval.
            long deadline =
                System.currentTimeMillis() +
                APPROVAL_TIMEOUT_MS;

            synchronized (lock) {

                while (
                    !closed &&
                    id.equals(outgoingId) &&
                    outgoingDecision == 0
                ) {

                    long remaining =
                        deadline - System.currentTimeMillis();

                    if (remaining <= 0) {
                        break;
                    }

                    lock.wait(remaining);
                }

                if (closed) {
                    return;
                }

                if (!id.equals(outgoingId) ||
                    outgoingDecision != 1) {

                    throw new Exception(
                        "File transfer was not approved"
                    );
                }
            }

            // Send file in small ordered chunks.
            try (InputStream input =
                     resolver.openInputStream(uri)) {

                if (input == null) {
                    throw new Exception(
                        "Could not open selected file"
                    );
                }

                byte[] buffer = new byte[CHUNK_SIZE];

                long transferred = 0;
                int sequence = 0;
                int count;

                while ((count = input.read(buffer)) != -1) {

                    if (count == 0) {
                        continue;
                    }

                    if (transferred + count > size) {
                        throw new Exception(
                            "File changed during transfer"
                        );
                    }

                    byte[] chunk = new byte[count];

                    System.arraycopy(
                        buffer,
                        0,
                        chunk,
                        0,
                        count
                    );

                    JSONObject message = new JSONObject();

                    message.put("id", id);
                    message.put("seq", sequence);
                    message.put(
                        "data",
                        Base64.encodeToString(
                            chunk,
                            Base64.NO_WRAP
                        )
                    );

                    if (!transport.sendMessage(
                            "FILE_CHUNK",
                            message
                    )) {

                        throw new Exception(
                            "Could not queue file chunk"
                        );
                    }

                    transferred += count;
                    sequence++;

                    listener.onProgress(
                        id,
                        transferred,
                        size,
                        true
                    );
                }

                if (transferred != size) {
                    throw new Exception(
                        "File size changed during transfer"
                    );
                }
            }

            JSONObject complete = new JSONObject();

            complete.put("id", id);
            complete.put("size", size);
            complete.put("sha256", hash);

            if (!transport.sendMessage(
                    "FILE_COMPLETE",
                    complete
            )) {

                throw new Exception(
                    "Could not complete file transfer"
                );
            }

            listener.onCompleted(
                id,
                name,
                true
            );

        } catch (Exception error) {

            sendCancel(id);

            listener.onError(
                error.getMessage() == null
                    ? "File transfer failed"
                    : error.getMessage()
            );

        } finally {

            synchronized (lock) {

                if (id.equals(outgoingId)) {

                    outgoingId = null;
                    outgoingDecision = 0;

                    lock.notifyAll();
                }
            }
        }
    }

    private String getDisplayName(Uri uri)
            throws Exception {

        try (Cursor cursor = resolver.query(
            uri,
            new String[]{
                OpenableColumns.DISPLAY_NAME
            },
            null,
            null,
            null
        )) {

            if (cursor != null && cursor.moveToFirst()) {

                int index = cursor.getColumnIndex(
                    OpenableColumns.DISPLAY_NAME
                );

                if (index >= 0) {
                    return cursor.getString(index);
                }
            }
        }

        throw new Exception(
            "Could not read file name"
        );
    }

    private long getFileSize(Uri uri)
            throws Exception {

        try (Cursor cursor = resolver.query(
            uri,
            new String[]{
                OpenableColumns.SIZE
            },
            null,
            null,
            null
        )) {

            if (cursor != null && cursor.moveToFirst()) {

                int index = cursor.getColumnIndex(
                    OpenableColumns.SIZE
                );

                if (index >= 0 &&
                    !cursor.isNull(index)) {

                    return cursor.getLong(index);
                }
            }
        }

        throw new Exception(
            "Could not determine file size"
        );
    }

    private String calculateSha256(Uri uri)
            throws Exception {

        MessageDigest digest =
            MessageDigest.getInstance("SHA-256");

        try (InputStream input =
                 resolver.openInputStream(uri)) {

            if (input == null) {
                throw new Exception(
                    "Could not read selected file"
                );
            }

            byte[] buffer = new byte[8192];

            int count;

            while ((count = input.read(buffer)) != -1) {
                digest.update(buffer, 0, count);
            }
        }

        return toHex(digest.digest());
    }

    private static String toHex(byte[] bytes) {

        StringBuilder result = new StringBuilder();

        for (byte value : bytes) {

            result.append(
                String.format(
                    java.util.Locale.ROOT,
                    "%02x",
                    value & 0xff
                )
            );
        }

        return result.toString();
    }

    // --------------------------------------------------
    // Incoming file offer
    // --------------------------------------------------

    public void onMessage(JSONObject message) {

        if (message == null) {
            return;
        }

        String type = message.optString(
            "type",
            ""
        );

        try {

            switch (type) {

                case "FILE_ACCEPT":
                    handleAccept(message);
                    break;

                case "FILE_REJECT":
                    handleReject(message);
                    break;

                case "FILE_OFFER":
                    handleOffer(message);
                    break;

                case "FILE_CHUNK":
                    handleChunk(message);
                    break;

                case "FILE_COMPLETE":
                    handleComplete(message);
                    break;

                case "FILE_CANCEL":
                    handleCancel(message);
                    break;
            }

        } catch (Exception error) {

            listener.onError(
                error.getMessage() == null
                    ? "Invalid file transfer message"
                    : error.getMessage()
            );
        }
    }

    private void handleAccept(JSONObject message) {

        String id = message.optString("id", "");

        synchronized (lock) {

            if (!id.equals(outgoingId)) {
                return;
            }

            outgoingDecision = 1;
            lock.notifyAll();
        }
    }

    private void handleReject(JSONObject message) {

        String id = message.optString("id", "");

        synchronized (lock) {

            if (!id.equals(outgoingId)) {
                return;
            }

            outgoingDecision = -1;
            lock.notifyAll();
        }
    }

    private void handleOffer(JSONObject message)
            throws Exception {

        String id = message.getString("id");
        String name = message.getString("name");
        long size = message.getLong("size");

        String mime = message.getString("mime");
        String hash = message.getString("sha256");

        if (!id.matches("[0-9a-f]{32}") ||
            name.trim().isEmpty() ||
            name.length() > 255 ||
            size <= 0 ||
            size > MAX_FILE_SIZE ||
            mime.length() > 127 ||
            !hash.matches("[0-9a-f]{64}")) {

            throw new Exception(
                "Invalid incoming file offer"
            );
        }

        synchronized (lock) {

            if (closed) {
                return;
            }

            if (incomingId != null) {

                throw new Exception(
                    "Another incoming transfer is active"
                );
            }

            incomingId = id;
            incomingName = name;
            incomingExpectedSize = size;
            incomingExpectedHash = hash;
        }

        // The application must ask the user to accept or reject.
        listener.onIncomingFileOffer(
            id,
            name,
            size,
            mime
        );
    }

    // --------------------------------------------------
    // Explicit receiver approval
    // --------------------------------------------------

    public boolean acceptIncomingFile(
        String id,
        Uri destination
    ) {

        if (id == null || destination == null) {
            return false;
        }

        synchronized (lock) {

            if (
                closed ||
                !id.equals(incomingId) ||
                incomingOutput != null
            ) {
                return false;
            }

            try {

                OutputStream output =
                    resolver.openOutputStream(destination, "w");

                if (output == null) {
                    return false;
                }

                incomingOutput = output;

                incomingDigest =
                    MessageDigest.getInstance("SHA-256");

                incomingReceivedSize = 0;
                incomingSequence = 0;

                if (!transport.sendMessage(
                        "FILE_ACCEPT",
                        createIdMessage(id)
                )) {

                    closeIncomingOutput();

                    return false;
                }

                return true;

            } catch (Exception error) {

                closeIncomingOutput();

                listener.onError(
                    "Could not create destination file"
                );

                return false;
            }
        }
    }

    public boolean rejectIncomingFile(String id) {

        synchronized (lock) {

            if (!idMatchesIncoming(id)) {
                return false;
            }

            boolean sent = transport.sendMessage(
                "FILE_REJECT",
                createIdMessage(id)
            );

            clearIncomingState();

            return sent;
        }
    }

    private boolean idMatchesIncoming(String id) {

        return id != null &&
               id.equals(incomingId);
    }

    // --------------------------------------------------
    // Incoming data chunks
    // --------------------------------------------------

    private void handleChunk(JSONObject message)
            throws Exception {

        String id = message.getString("id");

        synchronized (lock) {

            if (
                closed ||
                !idMatchesIncoming(id) ||
                incomingOutput == null
            ) {
                throw new Exception(
                    "Unexpected file chunk"
                );
            }

            int sequence = message.getInt("seq");

            if (sequence != incomingSequence) {
                throw new Exception(
                    "File chunk order mismatch"
                );
            }

            byte[] chunk = Base64.decode(
                message.getString("data"),
                Base64.NO_WRAP
            );

            if (
                chunk.length == 0 ||
                chunk.length > CHUNK_SIZE ||
                incomingReceivedSize + chunk.length >
                    incomingExpectedSize
            ) {

                throw new Exception(
                    "Invalid file chunk size"
                );
            }

            incomingOutput.write(chunk);

            incomingDigest.update(chunk);

            incomingReceivedSize += chunk.length;
            incomingSequence++;

            listener.onProgress(
                id,
                incomingReceivedSize,
                incomingExpectedSize,
                false
            );
        }
    }

    // --------------------------------------------------
    // Incoming completion and integrity verification
    // --------------------------------------------------

    private void handleComplete(JSONObject message)
            throws Exception {

        String id = message.getString("id");

        synchronized (lock) {

            if (
                !idMatchesIncoming(id) ||
                incomingOutput == null
            ) {
                throw new Exception(
                    "Unexpected file completion"
                );
            }

            long declaredSize =
                message.getLong("size");

            String declaredHash =
                message.getString("sha256");

            if (
                declaredSize != incomingExpectedSize ||
                incomingReceivedSize != incomingExpectedSize ||
                !incomingExpectedHash.equals(declaredHash)
            ) {

                closeIncomingOutput();
                clearIncomingState();

                throw new Exception(
                    "File size or checksum mismatch"
                );
            }

            String actualHash = toHex(
                incomingDigest.digest()
            );

            if (!actualHash.equals(declaredHash)) {

                closeIncomingOutput();
                clearIncomingState();

                throw new Exception(
                    "File integrity verification failed"
                );
            }

            String name = incomingName;

            incomingOutput.flush();
            closeIncomingOutput();

            clearIncomingState();

            listener.onCompleted(
                id,
                name,
                false
            );
        }
    }

    // --------------------------------------------------
    // Cancel and cleanup
    // --------------------------------------------------

    private void handleCancel(JSONObject message) {

        String id = message.optString("id", "");

        synchronized (lock) {

            if (idMatchesIncoming(id)) {

                closeIncomingOutput();
                clearIncomingState();

                listener.onError(
                    "Incoming file transfer cancelled"
                );
            }

            if (id.equals(outgoingId)) {

                outgoingDecision = -1;
                lock.notifyAll();
            }
        }
    }

    private JSONObject createIdMessage(String id) {

        JSONObject message = new JSONObject();

        try {
            message.put("id", id);
        } catch (JSONException ignored) {
        }

        return message;
    }

    private void sendCancel(String id) {

        try {

            transport.sendMessage(
                "FILE_CANCEL",
                createIdMessage(id)
            );

        } catch (Exception ignored) {
        }
    }

    private void closeIncomingOutput() {

        if (incomingOutput != null) {

            try {
                incomingOutput.close();
            } catch (Exception ignored) {
            }

            incomingOutput = null;
        }
    }

    private void clearIncomingState() {

        closeIncomingOutput();

        incomingId = null;
        incomingName = null;

        incomingExpectedSize = 0;
        incomingReceivedSize = 0;

        incomingSequence = 0;

        incomingExpectedHash = null;
        incomingDigest = null;
    }

    public void close() {

        synchronized (lock) {

            if (closed) {
                return;
            }

            closed = true;

            outgoingDecision = -1;

            lock.notifyAll();

            clearIncomingState();
        }

        executor.shutdownNow();
    }
}
