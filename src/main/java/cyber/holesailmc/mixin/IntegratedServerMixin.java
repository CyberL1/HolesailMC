package cyber.holesailmc.mixin;

import cyber.holesailmc.HolesailManager;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

//? if >=26.1
import net.minecraft.server.MinecraftServer;
//?else
//import net.minecraft.world.level.GameType;

@Mixin(IntegratedServer.class)
public class IntegratedServerMixin {
    @Unique
    private static final HolesailManager holesailManager = HolesailManager.getInstance();
    @Unique
    private static String connectionString;

    //? if >=26.1 {
    @Inject(method = "publishServer(Lnet/minecraft/server/MinecraftServer$MultiplayerScope;I)Z", at = @At("RETURN"))
    private void publishServer(MinecraftServer.MultiplayerScope scope, int port, CallbackInfoReturnable<Boolean> cir) {
        //?} else {
    /*@Inject(method = "publishServer", at = @At("RETURN"))
    private void publishServer(GameType gameType, boolean bl, int port, CallbackInfoReturnable<Boolean> cir) {
        *///?}
        if (!cir.getReturnValue() || !Files.exists(holesailManager.GetBinaryFile())) return;

        Process process = holesailManager.StartProcessFor(port);
        CompletableFuture<Boolean> listening = new CompletableFuture<>();

        Thread.ofVirtual().start(() -> {
            try (BufferedReader reader = process.inputReader()) {
                try {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        if (line.contains("Connect with key")) {
                            connectionString = "hs://" + line.split("hs://")[1].replace("\u001B[0m\u001B[0m│", "").trim();
                            listening.complete(true);
                        }
                    }
                } catch (IOException e) {
                    throw new RuntimeException(e);
                }
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        });

        listening.orTimeout(15, TimeUnit.SECONDS).thenAccept(success -> {
            IntegratedServer server = Minecraft.getInstance().getSingleplayerServer();

            if (!success || !Objects.requireNonNull(server).isPublished() || server.getPort() != port) return;

            Minecraft.getInstance().execute(() -> {
                LocalPlayer player = Minecraft.getInstance().player;

                if (player != null) {
                    player
                            //? if >=26.1
                            .sendSystemMessage(Component.literal("Local game exposed through Holesail [").append(Component.literal("Click to copy").withStyle(style ->
                                            //? else
                                            //.displayClientMessage(Component.literal("Local game exposed through Holesail [").append(Component.literal("Click to copy").withStyle(style ->
                                            style.withColor(ChatFormatting.GREEN)
                                                    //? if >1.21.1 {
                                                    .withClickEvent(new ClickEvent.CopyToClipboard(connectionString))
                                                    .withHoverEvent(new HoverEvent.ShowText(Component.translatable("chat.copy.click")))
                                    //?} else {
                                    /*.withClickEvent(new ClickEvent(ClickEvent.Action.COPY_TO_CLIPBOARD, connectionString))
                                    .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.translatable("chat.copy.click")))
*///?}
                                    //? if >26.1
                            )).append(Component.literal("]")));
                    //? else
                    //)).append(Component.literal("]")), false);
                }
            });
        });
    }
}