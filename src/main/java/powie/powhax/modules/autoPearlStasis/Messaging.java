package powie.powhax.modules.autoPearlStasis;

import com.google.gson.JsonObject;
import powie.powhax.Powhax;
import powie.powhax.modules.autoPearlStasis.AutoPearlStasis.InfoType;

public final class Messaging {
    public sealed interface NetworkMessage {
        static NetworkMessage decode(String json) {
            JsonObject obj = Powhax.GSON.fromJson(json, JsonObject.class);
            String type = obj.has("type") ? obj.get("type").getAsString() : "";

            return switch (type) {
                case PullRequest.TYPE -> Powhax.GSON.fromJson(obj, PullRequest.class);
                case SetUsername.TYPE -> Powhax.GSON.fromJson(obj, SetUsername.class);
                case PearlStatus.TYPE -> Powhax.GSON.fromJson(obj, PearlStatus.class);
                case PullerStatus.TYPE -> Powhax.GSON.fromJson(obj, PullerStatus.class);
                case SendInfo.TYPE -> Powhax.GSON.fromJson(obj, SendInfo.class);
                default -> throw new IllegalArgumentException("Unknown message type '" + type + "' in: " + json);
            };
        }
    }

    // Main to Puller
    public record PullRequest(String type, String reason) implements NetworkMessage {
        static final String TYPE = "pull";

        PullRequest(String reason) {
            this(TYPE, reason);
        }
    }

    public record SetUsername(String type, String username) implements NetworkMessage {
        static final String TYPE = "setUsername";

        SetUsername(String username) {
            this(TYPE, username);
        }
    }

    // Puller to Main
    record PearlStatus(String type, boolean loaded) implements NetworkMessage {
        static final String TYPE = "pearlStatus";

        PearlStatus(boolean loaded) {
            this(TYPE, loaded);
        }
    }

    public record PullerStatus(String type, String pullerUsername, String server) implements NetworkMessage {
        static final String TYPE = "pullerStatus";

        PullerStatus(String pullerUsername, String server) {
            this(TYPE, pullerUsername, server);
        }
    }

    public record SendInfo(String type, InfoType infoType, String message) implements NetworkMessage {
        static final String TYPE = "sendInfo";

        SendInfo(InfoType infoType, String message) {
            this(TYPE, infoType, message);
        }
    }
}
