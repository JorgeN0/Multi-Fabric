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
        Coordinator coordinator = new Coordinator(bind, port, secret);
        coordinator.start();
        System.out.println("MultiFabric coordinator on " + bind + ":" + coordinator.port());
        Thread.currentThread().join();
    }
}
