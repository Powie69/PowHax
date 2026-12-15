package powie.powhax.modules.autoPearlStasis;

import powie.powhax.modules.autoPearlStasis.AutoPearlStasis.InfoType;

import java.io.IOException;

import static meteordevelopment.meteorclient.MeteorClient.EVENT_BUS;

public abstract class PearlStasisPeer {
    protected final AutoPearlStasis m;
    protected final PeerSocket socket;
    private long lastRequestTime;

    protected PearlStasisPeer(AutoPearlStasis module) {
        m = module;
        socket = createSocket();
    }

    protected abstract PeerSocket createSocket();

    protected abstract void testConnection();

    protected boolean isOnCooldown() {
        long now = System.currentTimeMillis();
        if (now - lastRequestTime < m.requestCooldown.get()) return true;
        lastRequestTime = now;
        return false;
    }

    protected void resetCooldown() {
        lastRequestTime = 0;
    }

    protected boolean hasConnection() {
        return socket.connection != null && socket.connection.isOpen();
    }

    protected void logInfo(InfoType infoType, String message) {
        switch (infoType) {
            case info -> m.info(message);
            case error -> m.error(message);
            default -> throw new IllegalArgumentException("Invalid info type: " + infoType);
        }
    }

    protected abstract class PeerSocket {
        protected final int port;

        protected volatile LineSocket connection;
        protected volatile boolean running = true;

        protected PeerSocket(int port) {
            this.port = port;
        }

        protected void start() {
            Thread thread = new Thread(this::loop, "pearl-stasis-" + getClass().getSimpleName().toLowerCase());
            thread.setDaemon(true);
            thread.start();
        }

        private void loop() {
            while (running) {
                try {
                    connect();
                    connection.listen(this::onMessage, this::onDisconnect);
                    onConnected();

                    while (running && connection.isOpen()) sleep(200);
                } catch (IOException e) {
                    onIOException(e);
                }

                if (!running) return;
                sleep(reconnectDelayMs());
            }
        }

        protected abstract void connect() throws IOException;

        protected abstract long reconnectDelayMs();

        protected void onConnected() {
        }

        protected void onIOException(IOException e) {
            if (running) m.info("Connection failed: " + e.getMessage());
        }

        protected void onMessage(String message) {
            Messaging.NetworkMessage msg;
            try {
                msg = Messaging.NetworkMessage.decode(message);
            } catch (Exception e) {
                m.error("Ignoring bad message: " + message);
                return;
            }
            handleMessage(msg);
        }

        protected void onDisconnect() {
            EVENT_BUS.post(UpdateInfoTableEvent.disconnected());
            m.info("Connection lost.");
        }

        protected void send(String message) {
            if (connection != null) connection.send(message);
        }

        protected void stop() {
            running = false;
            if (connection != null) connection.close();
        }

        protected abstract void handleMessage(Messaging.NetworkMessage msg);

        protected void sleep(long ms) {
            try {
                Thread.sleep(ms);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                running = false;
            }
        }
    }
}
