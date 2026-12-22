package io.github.jorgen0.multifabric.coordinator;

public final class Main {
    public static void main(String[] args) throws Exception {
        String bind = System.getenv().getOrDefault("MULTIFABRIC_BIND", "127.0.0.1");
        int port = Integer.parseInt(System.getenv().getOrDefault("MULTIFABRIC_PORT", "7420"));
        String secret = System.getenv("MULTIFABRIC_SECRET");
        if (secret == null || secret.isBlank()) {
            System.err.println("Set MULTIFABRIC_SECRET first.");
            System.exit(1);
        }
        // The mod trims its copy, so trim ours too or a stray space reads as a wrong secret.
        Coordinator coordinator = new Coordinator(bind, port, secret.trim());
        coordinator.start();
        System.out.println("MultiFabric coordinator on " + bind + ":" + coordinator.port());
        // Every other thread is a daemon, so this one waits forever to keep the program running.
        Thread.currentThread().join();
    }
}
