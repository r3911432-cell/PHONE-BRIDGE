
package com.phonebridge;

public final class BridgeSession {

    private static volatile PhoneBridgeClient client;

    private BridgeSession() {
    }

    public static void setClient(PhoneBridgeClient value) {
        client = value;
    }

    public static PhoneBridgeClient getClient() {
        return client;
    }

    public static void clearClient(PhoneBridgeClient expected) {
        if (client == expected) {
            client = null;
        }
    }
}
