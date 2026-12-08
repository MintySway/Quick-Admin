package fi.MintySway.quick_admin;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;

public class Quick_admin implements ModInitializer {

    @Override
    public void onInitialize() {
        QuickAdminConfig.load();
        QuickAdminCommands.register();
        ServerLifecycleEvents.SERVER_STARTED.register(QuickAdminData::load);
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> QuickAdminData.save());
    }
}
