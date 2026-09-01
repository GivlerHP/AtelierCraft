package ru.givler.ateliercraft.editor.rip.client;

public final class RipFeedback {
    private static String message;
    private static long until;

    private RipFeedback() {}

    public static void show(String text) {
        message = text;
        until = System.currentTimeMillis() + 3500L;
    }

    public static String get() {
        if (message != null && System.currentTimeMillis() > until) message = null;
        return message;
    }
}
