package com.mct.core.handler;

import com.mct.core.motion.MotionController;
import com.mct.core.motion.MotionException;
import com.mct.core.motion.MotionRuntime;
import com.mct.core.state.ClientStateTracker;
import com.mct.core.recording.RecordingController;
import com.mct.core.util.ActionException;
import java.util.Map;
import net.minecraft.client.MinecraftClient;

public final class ActionDispatcher {

    private final ChatHandler chat;
    private final StatusHandler status;
    private final InputHandler input;
    private final MovementHandler movement;
    private final GuiInventoryHandler guiInventory;
    private final SessionHandler session;
    private final WorldHandler world;
    private final SignBookHandler signBook;
    private final EntityCombatHandler entityCombat;
    private final ContainerCraftHandler containerCraft;

    public ActionDispatcher(MinecraftClient client) {
        ClientStateTracker stateTracker = ClientStateTracker.getInstance();
        this.chat = new ChatHandler(client, stateTracker);
        this.status = new StatusHandler(client, stateTracker);
        this.input = new InputHandler(client, stateTracker);
        MotionRuntime.getInstance().bindInput(input);
        this.movement = new MovementHandler(client, stateTracker, input);
        this.guiInventory = new GuiInventoryHandler(client, stateTracker);
        this.session = new SessionHandler(client, stateTracker);
        this.world = new WorldHandler(client, stateTracker);
        this.signBook = new SignBookHandler(client, stateTracker);
        this.entityCombat = new EntityCombatHandler(client, stateTracker, movement, input);
        this.containerCraft = new ContainerCraftHandler(client, stateTracker);
    }

    public Map<String, Object> execute(String action, Map<String, Object> params) {
        if (action.startsWith("motion.")) {
            try { return MotionController.getInstance().handle(action, params); }
            catch (MotionException failure) {
                throw new ActionException(failure.getCode(), failure.getMessage(), failure.getDetails());
            }
        }
        if (MotionController.getInstance().isActive() && !MotionController.allowsConcurrent(action)) {
            throw new ActionException("MOTION_ACTIVE", "Stop the active motion before sending this control");
        }
        if (action.startsWith("recording.")) {
            try { return RecordingController.getInstance().handle(action, params); }
            catch (RecordingController.RecordingException failure) {
                throw new ActionException(failure.getCode(), failure.getMessage());
            }
        }
        if (action.startsWith("chat.")) {
            return chat.handle(action, params);
        }
        if (action.startsWith("status.") || action.startsWith("screen.") || action.equals("position.get") || action.equals("rotation.get") || action.equals("wait.perform")) {
            return status.handle(action, params);
        }
        if (action.startsWith("input.")) {
            return input.handle(action, params);
        }
        if (action.startsWith("look.") || action.startsWith("move.")) {
            return movement.handle(action, params);
        }
        if (action.startsWith("inventory.") || action.startsWith("gui.") || action.startsWith("capture.screenshot")) {
            return guiInventory.handle(action, params);
        }
        if (action.startsWith("hud.") || action.startsWith("client.") || action.startsWith("resourcepack.")) {
            return session.handle(action, params);
        }
        if (action.startsWith("block.")) {
            return world.handle(action, params);
        }
        if (action.startsWith("sign.") || action.startsWith("book.")) {
            return signBook.handle(action, params);
        }
        if (action.startsWith("entity.") || action.startsWith("combat.")) {
            return entityCombat.handle(action, params);
        }
        if (action.startsWith("craft.")) {
            return containerCraft.handle(action, params);
        }
        throw new ActionException("INVALID_ACTION");
    }
}
