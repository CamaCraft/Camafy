package net.camacraft.camafy.mixin.client.pointblankpose;

import net.camacraft.camafy.client.render.GuiEntityRender;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Players holding a Point Blank 2.2 gun are drawn looking where they look (0.1.144, patch {@code pointblank_player_look};
 * switch {@code -Dcamafy.pointBlankPlayerLook=false}). With Player Animator, Point Blank draws a gun holder in third person
 * through its own animations, whose head keyframes hold the head straight along the body; a last layer then puts the view's
 * pitch and yaw back onto the head and both arms ({@code PlayerAnimationPartGroup.correctRotation}). That layer asked
 * whether <em>this client's</em> player held a gun, not the player being drawn, and stood down while any screen was open.
 * So whenever the local player's hands were empty (or held anything but a gun), or the chat was open, every other gun
 * holder (players and player NPCs alike) looked straight along its body and level, up to 75 degrees beside what it looked
 * at, and its head and gun swung onto the target the moment the local player took a gun in hand.
 *
 * <p>Here the layer asks the hand of the player it draws, and stands down only while a GUI portrait is drawn (the
 * inventory's paper doll, {@link GuiEntityRender}), which is what the screen check was for. Plain Mixin, by name
 * ({@code @Pseudo}, production names: Point Blank is a production-only mod here), client only, applied only with Point
 * Blank 2.2 and Player Animator ({@code CamafyMixinPlugin}). The redirects are of Point Blank's own private method; their
 * priority is above 1000 and nothing is required, so another mod's change there wins and this one is skipped.</p>
 */
@Pseudo
@Mixin(targets = "com.vicmatskiv.pointblank.compat.playeranimator.PlayerAnimationPartGroup", remap = false, priority = 1500)
public abstract class PlayerAnimationLookMixin {
    /** The hand asked is the drawn player's ({@code player}, the method's own argument), not this client's player's. */
    @Redirect(method = "correctRotation(Lnet/minecraft/world/entity/player/Player;Ljava/lang/String;)Ljava/util/Optional;",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;m_21205_()Lnet/minecraft/world/item/ItemStack;", remap = false),
            remap = false, require = 0)
    private static ItemStack camafy$drawnPlayersHand(Player local, Player player, String part) {
        if (player != null) return player.getMainHandItem();
        return local == null ? ItemStack.EMPTY : local.getMainHandItem();
    }

    /** A screen counts only while a portrait is drawn in it: the world behind the chat or a menu keeps its looks. */
    @Redirect(method = "correctRotation(Lnet/minecraft/world/entity/player/Player;Ljava/lang/String;)Ljava/util/Optional;",
            at = @At(value = "FIELD", target = "Lnet/minecraft/client/Minecraft;f_91080_:Lnet/minecraft/client/gui/screens/Screen;",
                    opcode = Opcodes.GETFIELD, remap = false),
            remap = false, require = 0)
    private static Screen camafy$portraitsOnly(Minecraft mc) {
        Screen screen = mc.screen;
        return screen != null && GuiEntityRender.active() ? screen : null;
    }
}
