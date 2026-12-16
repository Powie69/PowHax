package powie.powhax.modules.autoPearlStasis;

import com.mojang.blaze3d.Blaze3D;
import meteordevelopment.meteorclient.gui.GuiTheme;
import meteordevelopment.meteorclient.gui.widgets.WWidget;
import meteordevelopment.meteorclient.gui.widgets.containers.WHorizontalList;
import meteordevelopment.meteorclient.gui.widgets.containers.WTable;
import meteordevelopment.meteorclient.gui.widgets.containers.WVerticalList;
import meteordevelopment.meteorclient.gui.widgets.pressable.WButton;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.Utils;
import meteordevelopment.meteorclient.utils.misc.Keybind;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.EntityType;
import powie.powhax.Powhax;

import java.net.URI;
import java.util.Set;

import static meteordevelopment.meteorclient.MeteorClient.EVENT_BUS;

public class AutoPearlStasis extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgTriggers = settings.createGroup("Triggers");
    private final SettingGroup sgPuller = settings.createGroup("Puller");

    // General
    final Setting<Role> role = sgGeneral.add(new EnumSetting.Builder<Role>()
        .name("role")
        .description("""
            - Main: The account that has the pearl loaded in the stasis
            - Puller: The account that will pull the pearl
            """)
        .defaultValue(Role.Main)
        .onChanged(this::handleRoleSwitchingWhileActive)
        .build()
    );

    final Setting<Integer> serverPort = sgGeneral.add(new IntSetting.Builder()
        .name("port")
        .description("The network port used for the connection. (so Main and Puller can connect)")
        .defaultValue(67)
        .range(1, 65535)
        .noSlider()
        .build()
    );

    final Setting<Integer> requestCooldown = sgGeneral.add(new IntSetting.Builder()
        .name("request-cooldown")
        .description("Minimum time between pull requests in milliseconds to prevent spam.")
        .defaultValue(100)
        .min(0)
        .sliderMax(500)
        .build()
    );

    // Triggers
    private final Setting<Keybind> triggerBind = sgTriggers.add(new KeybindSetting.Builder()
        .name("trigger-bind")
        .description("The keybind to manually trigger pearl stasis")
        .visible(() -> role.get() == Role.Main)
        .action(this::handleTriggerBind)
        .build()
    );

    private final Setting<Boolean> triggerBindWhenInScreen = sgTriggers.add(new BoolSetting.Builder()
        .name("trigger-bind-in-screens")
        .description("Whether to trigger the keybind in screens (e.g inventory, crafting, chat, etc)")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> triggerBindWhenTyping = sgTriggers.add(new BoolSetting.Builder()
        .name("trigger-bind-when-tpying")
        .description("Whether to trigger the keybind when your using an input box")
        .defaultValue(false)
        .visible(triggerBindWhenInScreen::get)
        .build()
    );

    final Setting<Integer> health = sgTriggers.add(new IntSetting.Builder()
        .name("health")
        .description("Automatically disconnects when health is lower or equal to this value. Set to 0 to disable.")
        .defaultValue(6)
        .range(0, 19)
        .sliderMax(19)
        .visible(() -> role.get() == Role.Main)
        .build()
    );

    final Setting<Boolean> smart = sgTriggers.add(new BoolSetting.Builder()
        .name("predict-incoming-damage")
        .description("Disconnects when it detects you're about to take enough damage to set you under the 'health' setting.")
        .defaultValue(true)
        .visible(() -> role.get() == Role.Main)
        .build()
    );

    final Setting<Integer> totemPops = sgTriggers.add(new IntSetting.Builder()
        .name("totem-pops")
        .description("Disconnects when you have popped this many totems. Set to 0 to disable.")
        .defaultValue(0)
        .min(0)
        .visible(() -> role.get() == Role.Main)
        .build()
    );

    final Setting<Boolean> onlyTrusted = sgTriggers.add(new BoolSetting.Builder()
        .name("only-trusted")
        .description("Disconnects when a player not on your friends list appears in render distance.")
        .defaultValue(false)
        .visible(() -> role.get() == Role.Main)
        .build()
    );

    final Setting<Set<EntityType<?>>> entities = sgTriggers.add(new EntityTypeListSetting.Builder()
        .name("entities")
        .description("Disconnects when a specified entity is present within a specified range.")
        .visible(() -> role.get() == Role.Main)
        .build()
    );

    // Puller
    final Setting<BlockPos> trapdoorPos = sgPuller.add(new BlockPosSetting.Builder()
        .name("trapdoor-position")
        .description("The position of the trapdoor")
        .onChanged(this::handleTrapdoorBlockPosChange)
        .visible(() -> role.get() == Role.Puller)
        .build()
    );

    final Setting<Boolean> rotate = sgPuller.add(new BoolSetting.Builder()
        .name("rotate")
        .description("whether you should rotate towards the trapdoor.")
        .defaultValue(false)
        .visible(() -> role.get() == Role.Puller)
        .build()
    );

    final Setting<Boolean> pullIfNotLooking = sgPuller.add(new BoolSetting.Builder()
        .name("pull-if-not-looking")
        .description("Whether to pull trapdoor even if your not looking at it")
        .defaultValue(true)
        .visible(() -> role.get() == Role.Puller && !rotate.get())
        .build()
    );

    private PearlStasisPeer peer;

    private GuiTheme theme;
    private WTable table;
    private String connectionUsername = "", connectionAddress = "", isPearlLoaded = "No";

    /**
     * <p>TODO: auto pearl reload</p>
     * <p>TODO: better ux for folia servers</p>
     */
    public AutoPearlStasis() {
        super(Powhax.CATEGORY,
            "auto-pearl-stasis",
            "Automatically triggers your pearl stasis you when certain requirements are met.\n2nd account required",
            "Auto pearl puller");
    }

    // Activation/Deactivation
    @Override
    public void onActivate() {
        activatePeer();
    }

    @Override
    public void onDeactivate() {
        deactivatePeer();
        connectionUsername = "";
        connectionAddress = "";
        isPearlLoaded = "No";
        fillInfoTable();
    }

    private void activatePeer() {
        peer = role.get() == Role.Main ? new Main(this) : new Puller(this);
        EVENT_BUS.subscribe(peer);
    }

    private void deactivatePeer() {
        if (peer == null) return;
        EVENT_BUS.unsubscribe(peer);
        peer.socket.stop();
        peer = null;
    }

    private void handleRoleSwitchingWhileActive(Role v) {
        if (!isActive()) return;
        deactivatePeer();
        activatePeer();
    }

    // GUI
    @Override
    public WWidget getWidget(GuiTheme theme) {
        WVerticalList l = theme.verticalList();

        WTable table = theme.table();
        this.table = table;
        this.theme = theme;
        fillInfoTable();
        l.add(table).padLeft(6);

        l.add(theme.horizontalSeparator()).expandX();
        WHorizontalList buttons = l.add(theme.horizontalList()).expandX().padHorizontal(6).widget();

        WButton openGuideButton = buttons.add(theme.button("Open Guide")).expandX().widget();
        openGuideButton.action = () -> Blaze3D.openUri(URI.create("https://github.com/Powie69/PowHax/wiki/Auto-Pearl-Stasis-Guide"));
        WButton testConnectionButton = buttons.add(theme.button("Test Connection")).expandX().widget();
        testConnectionButton.action = this::handleTestConnection;
        return l;
    }

    @Override
    public String getInfoString() {
        if (role.get() == Role.Main) {
            if (peer instanceof Main main)
                return "Main | Pearl loaded: " + isPearlLoaded + " | Popped: " + main.pops;
            return "Main | Not Connected";
        }
        return "Puller | " + connectionUsername;
    }

    @EventHandler
    private void onAutoPearlStasisUpdateInfoTable(UpdateInfoTableEvent event) {
        if (event.username() != null) connectionUsername = event.username();
        if (event.connection() != null) connectionAddress = event.connection();
        if (event.pearlStatus() != null) isPearlLoaded = event.pearlStatus() ? "Yes" : "No";

        mc.execute(this::fillInfoTable);
    }

    private void fillInfoTable() {
        if (theme == null || table == null) return;
        table.clear();
        String role = peer instanceof Main ? "Puller's" : "Main's";
        table.add(theme.label(role + " username: " + connectionUsername));
        table.row();
        table.add(theme.label(role + " connection: " + connectionAddress));
        table.row();
        table.add(theme.label("Is pearl loaded: " + isPearlLoaded));
    }

    private void handleTestConnection() {
        if (peer != null) peer.testConnection();
    }

    //
    private void handleTrapdoorBlockPosChange(BlockPos blockPos) {
        if (role.get() != Role.Puller || !(peer instanceof Puller puller) || !Utils.canUpdate()) return;
        puller.sendPullerStatus();
    }

    private void handleTriggerBind() {
        if (!Utils.canUpdate() || !(peer instanceof Main main)) return;
        Screen screen = mc.gui.screen();
        if (screen != null) {
            if (!triggerBindWhenInScreen.get()) return;
            if (!triggerBindWhenTyping.get() && screen.isInputCaptured()) return;
        }
        main.requestPull("Pressed bind");
    }

    enum Role {
        Main,
        Puller
    }

    protected enum InfoType {
        info,
        error
    }

}
