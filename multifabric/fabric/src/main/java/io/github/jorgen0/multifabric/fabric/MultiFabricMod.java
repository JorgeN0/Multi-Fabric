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
    private volatile NodeClient client;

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
            client = new NodeClient(config.host(), config.port(), config.nodeId(), config.secret(),
                    m -> receive(server, m));
            client.start();
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            NodeClient c = client;
            client = null;
            if (c != null) c.close();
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

    private void send(MessageType type, String... fields) {
        NodeClient c = client;
        if (c != null) c.send(type, fields);
    }

    /** Runs on the link's network thread. */
    private void receive(MinecraftServer server, Message m) {
        if (m.type() == MessageType.WELCOME) {
            LOGGER.info("Linked to the coordinator. Other servers online: {}", m.fields());
            return;
        }
        String text = Relay.text(m);
        if (text == null) return;
        server.execute(() -> {
            // Stopping clears the client; after that nothing may be shown.
            if (client != null) server.getPlayerList().broadcastSystemMessage(Component.literal(text), false);
        });
    }
}
