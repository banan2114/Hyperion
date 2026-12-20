package dev.hyperion.profiler;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.tree.CommandNode;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class HyperionProfilerCommandsTest {
    @Test
    void registersBenchmarkStatusAndCancelForChatCompletion() {
        CommandDispatcher<FabricClientCommandSource> dispatcher = new CommandDispatcher<>();

        HyperionProfilerCommands.register(dispatcher);

        CommandNode<FabricClientCommandSource> hyperion = dispatcher.getRoot().getChild("hyperion");
        assertNotNull(hyperion);
        assertNotNull(hyperion.getCommand());
        assertEquals(Set.of("benchmark", "cancel", "status"), hyperion.getChildren().stream()
                .map(CommandNode::getName)
                .collect(Collectors.toSet()));
        for (CommandNode<FabricClientCommandSource> child : hyperion.getChildren()) {
            assertNotNull(child.getCommand(), child.getName());
        }
    }
}
