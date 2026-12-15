package powie.powhax.modules.autoPearlStasis;

import org.jetbrains.annotations.Nullable;

public record UpdateInfoTableEvent(
    @Nullable String username,
    @Nullable String connection,
    @Nullable Boolean pearlStatus
) {
    public static UpdateInfoTableEvent refresh() {
        return new UpdateInfoTableEvent(null, null, null);
    }

    public static UpdateInfoTableEvent connection(String username, String address) {
        return new UpdateInfoTableEvent(username, address, null);
    }

    public static UpdateInfoTableEvent pearlLoaded(boolean loaded) {
        return new UpdateInfoTableEvent(null, null, loaded);
    }

    public static UpdateInfoTableEvent disconnected() {
        return new UpdateInfoTableEvent("", "", false);
    }
}
