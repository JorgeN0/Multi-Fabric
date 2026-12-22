package io.github.jorgen0.multifabric.fabric;

import io.github.jorgen0.multifabric.common.Message;
import io.github.jorgen0.multifabric.common.MessageType;
import io.github.jorgen0.multifabric.common.NodeClient;
import java.io.IOException;
import java.nio.file.Path;
import net.fabricmc.api.DedicatedServerModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class MultiFabricMod implements DedicatedServerModInitializer {
    private static final Logger LOGGER = LoggerFactory.getLogger("multifabric");

    /** Null unless the server is running. Volatile: disconnects can fire on a network thread. */
    private volatile NodeClient link;

    @Override
    public void onInitializeServer() {
        Path file = FabricLoader.getInstance().getConfigDir().resolve("multifabric.properties");
        Config config;
        try {
            config = Config.load(file);
        } catch (IllegalArgumentException e) {
            LOGGER.error("MultiFabric link is off: {}", e.getMessage());
            return;
        } catch (IOException e) {
            LOGGER.error("MultiFabric link is off: cannot read or create {} (it must be UTF-8 text)", file, e);
            return;
        }
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            link = new NodeClient(config.host(), config.port(), config.nodeId(), config.secret(),
                    message -> receive(server, message));
            link.start();
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            NodeClient closing = link;
            link = null;
            if (closing != null) closing.close();
        });
        ServerMessageEvents.CHAT_MESSAGE.register((message, player, bound) -> {
            // /say and /me fire this too.
            if (bound.chatType().is(ChatType.CHAT)) {
                send(MessageType.CHAT, player.getScoreboardName(), message.decoratedContent().getString());
            }
        });
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) ->
                sendPlayer(MessageType.PLAYER_JOIN, handler.player));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) ->
                sendPlayer(MessageType.PLAYER_LEAVE, handler.player));
    }

    private void sendPlayer(MessageType type, ServerPlayer player) {
        send(type, player.getStringUUID(), player.getScoreboardName());
    }

    /** While the link is down the message is dropped, not kept for later. */
    private void send(MessageType type, String... fields) {
        NodeClient current = link; // read once: stopping the server may clear it
        if (current != null) current.send(type, fields);
    }

    /** Runs on the link's network thread, so showing the line has to wait for the main thread. */
    private void receive(MinecraftServer server, Message message) {
        if (message.type() == MessageType.WELCOME) {
            LOGGER.info("Linked to the coordinator. Other servers online: {}", message.fields());
            return;
        }
        String line = ChatLines.format(message);
        if (line == null) return;
        server.execute(() -> {
            // Stopping clears the link; after that nothing may be shown.
            if (link != null) server.getPlayerList().broadcastSystemMessage(Component.literal(line), false);
        });
    }
}
