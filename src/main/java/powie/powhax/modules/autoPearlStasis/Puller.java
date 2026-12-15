package powie.powhax.modules.autoPearlStasis;

import meteordevelopment.meteorclient.events.entity.EntityAddedEvent;
import meteordevelopment.meteorclient.events.entity.EntityRemovedEvent;
import meteordevelopment.meteorclient.utils.Utils;
import meteordevelopment.meteorclient.utils.player.PlayerUtils;
import meteordevelopment.meteorclient.utils.player.Rotations;
import meteordevelopment.meteorclient.utils.world.BlockUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import powie.powhax.modules.autoPearlStasis.Messaging.NetworkMessage;

import java.io.IOException;
import java.net.Socket;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import static meteordevelopment.meteorclient.MeteorClient.EVENT_BUS;
import static meteordevelopment.meteorclient.MeteorClient.mc;
import static powie.powhax.Powhax.GSON;
import static powie.powhax.Powhax.LOG;
import static powie.powhax.modules.autoPearlStasis.AutoPearlStasis.*;

public class Puller extends PearlStasisPeer {
    private final Set<UUID> hasPearlLoaded = new HashSet<>();

    private String mainAccountName;

    protected Puller(AutoPearlStasis module) {
        super(module);
        socket.start();
    }

    @Override
    protected PeerSocket createSocket() {
        return new WorkerSocket(m.serverPort.get());
    }

    @EventHandler
    private void onEntityAdded(EntityAddedEvent event) {
        if (event.entity instanceof ThrownEnderpearl pearl) shouldAddPearl(pearl);
    }

    @EventHandler
    private void onEntityRemoved(EntityRemovedEvent event) {
        if (!(event.entity instanceof ThrownEnderpearl pearl)) return;

        if (!hasPearlLoaded.remove(pearl.getUUID())) return;
        if (hasPearlLoaded.isEmpty()) {
            socket.send(GSON.toJson(new Messaging.PearlStatus(false)));
            EVENT_BUS.post(UpdateInfoTableEvent.pearlLoaded(false));
        }
        resetCooldown();
    }

    protected void pullPearl() {
        if (hasPearlLoaded.isEmpty() || isOnCooldown()) return;

        if (!(mc.level.getBlockState(m.trapdoorPos.get()).getBlock() instanceof TrapDoorBlock)) {
            printAndSendInfo("selected position is not a trapdoor", InfoType.error);
            return;
        }
        if (!PlayerUtils.isWithinReach(m.trapdoorPos.get())) {
            printAndSendInfo("selected position is out of reach", InfoType.error);
            return;
        }
        if (!mc.level.getBlockState(m.trapdoorPos.get()).getValue(TrapDoorBlock.OPEN)) {
            printAndSendInfo("trapdoor is closed", InfoType.error);
            return;
        }
        if (!m.pullIfNotLooking.get()
            && !m.rotate.get()
            && (!(mc.hitResult instanceof BlockHitResult bhr) || !m.trapdoorPos.get().equals(bhr.getBlockPos()))) {
            printAndSendInfo("Puller is not looking at trapdoor", InfoType.error);
            return;
        }

        if (m.rotate.get()) {
            Rotations.rotate( // todo: actually have it aim to the trapdoor
                Rotations.getYaw(m.trapdoorPos.get()),
                Rotations.getPitch(m.trapdoorPos.get()),
                this::interactWithTrapdoor);
        } else {
            interactWithTrapdoor();
        }
    }

    private void interactWithTrapdoor() {
        BlockUtils.interact(new BlockHitResult(
                Utils.vec3(m.trapdoorPos.get()),
                Direction.UP,
                m.trapdoorPos.get(),
                false),
            InteractionHand.MAIN_HAND,
            true);
    }

    private boolean isWithinTrapdoor(Vec3 pearlPos) {
        return Math.floor(pearlPos.x) == m.trapdoorPos.get().getX()
            && Math.floor(pearlPos.z) == m.trapdoorPos.get().getZ();
    }

    private void checkForAlreadyExistingPearls() {
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (entity instanceof ThrownEnderpearl pearl) shouldAddPearl(pearl);
        }
    }

    private void shouldAddPearl(ThrownEnderpearl pearl) {
        if (pearl.getOwner() != null
            && pearl.getOwner().getName().getString().equalsIgnoreCase(mainAccountName)
            && isWithinTrapdoor(pearl.position())) {
            hasPearlLoaded.add(pearl.getUUID());
            m.info("pearl loaded");
            if (!hasPearlLoaded.isEmpty()) {
                socket.send(GSON.toJson(new Messaging.PearlStatus(true)));
                EVENT_BUS.post(UpdateInfoTableEvent.pearlLoaded(true));
            }
        }
    }

    @Override
    protected void testConnection() {
        if (socket.connection == null) return;
        m.info(socket.connection.getRemoteAddress());
    }

    protected void sendPullerStatus() {
        socket.send(GSON.toJson(new Messaging.PullerStatus(
            mc.player.getName().getString(),
            Utils.getWorldName()
        )));
        EVENT_BUS.post(UpdateInfoTableEvent.refresh());
    }

    private void printAndSendInfo(String message, InfoType infoType) {
        logInfo(infoType, message);
        socket.send(GSON.toJson(new Messaging.SendInfo(infoType, message)));
    }

    protected class WorkerSocket extends PeerSocket {
        private static final int RECONNECT_DELAY_MS = 3000;

        private WorkerSocket(int port) {
            super(port);
        }

        @Override
        protected void connect() throws IOException {
            connection = new LineSocket(new Socket("localhost", port));
            m.info("Connected to main.");
        }

        @Override
        protected long reconnectDelayMs() {
            return RECONNECT_DELAY_MS;
        }

        @Override
        protected void onIOException(IOException e) {
            if (!running) return;
            m.info("Connection failed: " + e.getMessage());
            m.info("Attempting to reconnect in " + (RECONNECT_DELAY_MS / 1000) + " seconds...");
        }

        @Override
        protected void handleMessage(NetworkMessage msg) {
            switch (msg) {
                case Messaging.PullRequest pr -> {
                    m.info("Pull request: " + pr.reason());
                    mc.execute(Puller.this::pullPearl);
                }
                case Messaging.SetUsername su -> {
                    mainAccountName = su.username();
                    sendPullerStatus();
                    checkForAlreadyExistingPearls();
                    EVENT_BUS.post(UpdateInfoTableEvent.connection(
                        su.username(),
                        connection.getRemoteAddress()));
                    m.info("Set main account to: " + mainAccountName);
                }
                default -> LOG.error("Ignoring unexpected message from host: {}", msg);
            }
        }
    }
}
