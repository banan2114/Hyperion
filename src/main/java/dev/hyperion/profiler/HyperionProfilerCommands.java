package dev.hyperion.profiler;

import com.mojang.brigadier.CommandDispatcher;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;

/** Brigadier commands used by both chat completion and local command execution. */
public final class HyperionProfilerCommands {
    private HyperionProfilerCommands() {
    }

    public static void register() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
                register(dispatcher));
    }

    static void register(CommandDispatcher<FabricClientCommandSource> dispatcher) {
        dispatcher.register(ClientCommandManager.literal("hyperion")
                .executes(context -> execute("hyperion"))
                .then(ClientCommandManager.literal("benchmark")
                        .executes(context -> execute("benchmark")))
                .then(ClientCommandManager.literal("cancel")
                        .executes(context -> execute("cancel")))
                .then(ClientCommandManager.literal("status")
                        .executes(context -> execute("status"))));
    }

    private static int execute(String command) {
        // Keep the existing benchmark/status/cancel state machine as the single
        // execution path. Fabric invokes this on Minecraft's client game thread.
        HyperionProfilerClient.onCommand(command);
        return 1;
    }
}
