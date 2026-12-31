package com.winlator.xserver;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.ViewConfiguration;

import androidx.collection.ArrayMap;
import androidx.collection.ArraySet;

import app.gamenative.wow.debug.DebugParts;
import app.gamenative.wow.debug.DebugTimeline;

import com.winlator.winhandler.MouseEventFlags;
import com.winlator.winhandler.WinHandler;
import com.winlator.xserver.events.ButtonPress;
import com.winlator.xserver.events.ButtonRelease;
import com.winlator.xserver.events.EnterNotify;
import com.winlator.xserver.events.Event;
import com.winlator.xserver.events.KeyPress;
import com.winlator.xserver.events.KeyRelease;
import com.winlator.xserver.events.LeaveNotify;
import com.winlator.xserver.events.MappingNotify;
import com.winlator.xserver.events.MotionNotify;
import com.winlator.xserver.events.PointerWindowEvent;

public class InputDeviceManager implements Pointer.OnPointerMotionListener, Keyboard.OnKeyboardListener, WindowManager.OnWindowModificationListener, XResourceManager.OnResourceLifecycleListener {
    private static final byte MOUSE_WHEEL_DELTA = 120;
    private static final int LOGGED_CHILDREN = 8;
    private Window pointWindow;
    private long movedAt;
    private long resizedAt;
    // For the log only: the last change that can put another window under the pointer or stop one from taking presses.
    private String change;
    private int changedId;
    private long changedAt;
    private boolean pressMissed;
    // The windows each held key was pressed in. More than one when it repeated while another window had the focus.
    private final ArrayMap<Byte, ArraySet<Window>> keyWindows = new ArrayMap<>();
    private final XServer xServer;
    private final Handler autoRepeatHandler = new Handler(Looper.getMainLooper());
    private byte currentRepeatingKeycode;
    private int currentRepeatingKeysym;
    private int currentRepeatingShiftedKeysym;
    private int repeatDelayMs = 500;
    private int repeatRateMs = 50;

    private final Runnable autoRepeatRunnable = new Runnable() {
        @Override
        public void run() {
            xServer.runOnInputThread(() -> {
                if (!xServer.keyboard.getPressedKeys().contains(currentRepeatingKeycode)) return;
                onKeyPress(currentRepeatingKeycode, currentRepeatingKeysym, currentRepeatingShiftedKeysym, true);
                autoRepeatHandler.postDelayed(this, repeatRateMs);
            });
        }
    };

    public InputDeviceManager(XServer xServer) {
        this.xServer = xServer;
        pointWindow = xServer.windowManager.rootWindow;
        xServer.windowManager.addOnWindowModificationListener(this);
        xServer.windowManager.addOnResourceLifecycleListener(this);
        xServer.pointer.addOnPointerMotionListener(this);
        xServer.keyboard.addOnKeyboardListener(this);

        repeatDelayMs = ViewConfiguration.getKeyRepeatTimeout();
        repeatRateMs = ViewConfiguration.getKeyRepeatDelay();
    }

    @Override
    public void onMapWindow(Window window) {
        noteChange("mapped", window);
        updatePointWindow();
    }

    @Override
    public void onUnmapWindow(Window window) {
        noteChange("unmapped", window);
        updatePointWindow();
    }

    @Override
    public void onChangeWindowZOrder(Window window) {
        noteChange("restacked", window);
        updatePointWindow();
    }

    @Override
    public void onUpdateWindowGeometry(Window window, boolean resized) {
        noteChange("moved or resized", window);
        updatePointWindow();
    }

    @Override
    public void onScreenResized(int width, int height) {
        resizedAt = SystemClock.uptimeMillis();
    }

    @Override
    public void onCreateResource(XResource resource) {
        noteChange("created", resource);
        updatePointWindow();
    }

    @Override
    public void onFreeResource(XResource resource) {
        noteChange("destroyed", resource);
        updatePointWindow();
    }

    @Override
    public void onUpdateWindowAttributes(Window window, Bitmask mask) {
        if (mask.isSet(WindowAttributes.FLAG_EVENT_MASK) || mask.isSet(WindowAttributes.FLAG_DO_NOT_PROPAGATE_MASK)) noteChange("other events", window);
    }

    private void noteChange(String what, XResource resource) {
        if (!DebugTimeline.on) return;
        change = what;
        changedId = resource.id;
        changedAt = SystemClock.uptimeMillis();
    }

    private void updatePointWindow() {
        Window pointWindow = xServer.windowManager.findPointWindow(xServer.pointer.getClampedX(), xServer.pointer.getClampedY());
        this.pointWindow = pointWindow != null ? pointWindow : xServer.windowManager.rootWindow;
    }

    public Window getPointWindow() {
        return pointWindow;
    }

    private void sendEvent(Window window, int eventId, Event event) {
        Window grabWindow = xServer.grabManager.getWindow();
        if (grabWindow != null && grabWindow.attributes.isEnabled()) {
            EventListener eventListener = xServer.grabManager.getEventListener();
            if (xServer.grabManager.isOwnerEvents() && window != null) {
                window.sendEvent(eventId, event, xServer.grabManager.getClient());
            }
            else if (eventListener.isInterestedIn(eventId)) {
                eventListener.sendEvent(event);
            }
        }
        else if (window != null && window.attributes.isEnabled()) {
            window.sendEvent(eventId, event);
        }
    }

    private void sendEvent(Window window, Bitmask eventMask, Event event) {
        Window grabWindow = xServer.grabManager.getWindow();
        if (grabWindow != null && grabWindow.attributes.isEnabled()) {
            EventListener eventListener = xServer.grabManager.getEventListener();
            if (xServer.grabManager.isOwnerEvents() && window != null) {
                window.sendEvent(eventMask, event, eventListener.client);
            }
            else if (eventListener.isInterestedIn(eventMask)) {
                eventListener.sendEvent(event);
            }
        }
        else if (window != null && window.attributes.isEnabled()) {
            window.sendEvent(eventMask, event);
        }
    }

    public void sendEnterLeaveNotify(Window windowA, Window windowB, PointerWindowEvent.Mode mode) {
        if (windowA == windowB) return;
        short x = xServer.pointer.getX();
        short y = xServer.pointer.getY();

        short[] localPointA = windowA.rootPointToLocal(x, y);
        short[] localPointB = windowB.rootPointToLocal(x, y);

        boolean sameScreenAndFocus = windowB.isAncestorOf(xServer.windowManager.getFocusedWindow());
        PointerWindowEvent.Detail detailA = PointerWindowEvent.Detail.NONLINEAR;
        PointerWindowEvent.Detail detailB = PointerWindowEvent.Detail.NONLINEAR;

        if (windowA.isAncestorOf(windowB)) {
            detailA = PointerWindowEvent.Detail.ANCESTOR;
            detailB = PointerWindowEvent.Detail.INFERIOR;
        }
        else if (windowB.isAncestorOf(windowA)) {
            detailB = PointerWindowEvent.Detail.ANCESTOR;
            detailA = PointerWindowEvent.Detail.INFERIOR;
        }

        Bitmask keyButMask = getKeyButMask();
        sendEvent(windowA, Event.LEAVE_WINDOW, new LeaveNotify(detailA, xServer.windowManager.rootWindow, windowA, null, x, y, localPointA[0], localPointA[1], keyButMask, mode, sameScreenAndFocus));
        sendEvent(windowB, Event.ENTER_WINDOW, new EnterNotify(detailB, xServer.windowManager.rootWindow, windowB, null, x, y, localPointB[0], localPointB[1], keyButMask, mode, sameScreenAndFocus));
    }

    @Override
    public void onPointerButtonPress(Pointer.Button button) {
        if (xServer.isRelativeMouseMovement()) {
            WinHandler winHandler = xServer.getWinHandler();
            int wheelDelta = button == Pointer.Button.BUTTON_SCROLL_UP ? MOUSE_WHEEL_DELTA : (button == Pointer.Button.BUTTON_SCROLL_DOWN ? -MOUSE_WHEEL_DELTA : 0);
            winHandler.mouseEvent(MouseEventFlags.getFlagFor(button, true), 0, 0, wheelDelta);
            if (DebugTimeline.on) DebugParts.input.line("X " + button + " down past the X windows, as a held mouse");
        }
        else {
            Window grabWindow = xServer.grabManager.getWindow();
            // A client's own grab asked for its buttons itself: Wine's clip window selects none, and the press went nowhere.
            boolean clientGrab = grabWindow != null && !xServer.grabManager.isReleaseWithButtons();
            Window window = clientGrab ? getOwnWindow(Event.BUTTON_PRESS) : null;
            if (grabWindow == null) {
                grabWindow = pointWindow.getAncestorWithEventId(Event.BUTTON_PRESS);
                if (grabWindow != null) xServer.grabManager.activatePointerGrab(grabWindow);
            }
            Window eventWindow = window != null ? window : grabWindow;
            logButton(button, true, eventWindow, clientGrab);

            if (eventWindow != null && grabWindow.attributes.isEnabled()) {
                Bitmask eventMask = createPointerEventMask();
                eventMask.unset(button.flag());

                short x = xServer.pointer.getX();
                short y = xServer.pointer.getY();
                short[] localPoint = eventWindow.rootPointToLocal(x, y);

                Window child = eventWindow.isAncestorOf(pointWindow) ? pointWindow : null;
                ButtonPress buttonPress = new ButtonPress(button.code(), xServer.windowManager.rootWindow, eventWindow, child, x, y, localPoint[0], localPoint[1], eventMask);
                if (clientGrab) sendEvent(window, Event.BUTTON_PRESS, buttonPress);
                else grabWindow.sendEvent(Event.BUTTON_PRESS, buttonPress);
            }
        }
    }

    /** The window under the pointer that gets [eventId]. During a grab only the grabbing client's, or null: the grab window then. */
    private Window getOwnWindow(int eventId) {
        boolean grabbed = xServer.grabManager.getWindow() != null;
        if (grabbed && !xServer.grabManager.isOwnerEvents()) return null;
        Window window = pointWindow.getAncestorWithEventId(eventId);
        return grabbed && window != null && !xServer.grabManager.getClient().isInterestedIn(eventId, window) ? null : window;
    }

    /** What the game could get of a tap: the addon's own log line for it is missing when the game ignored it. */
    private void logButton(Pointer.Button button, boolean pressed, Window to, boolean clientGrab) {
        if (!DebugTimeline.on) return;
        long now = SystemClock.uptimeMillis();
        String target = to == null ? "no window" : "window " + to.id + " (" + to.getWidth() + "x" + to.getHeight() + ")";
        DebugParts.input.line("X " + button + (pressed ? " down" : " up") + " to " + target + (clientGrab ? ", pointer grabbed by a program" : "")
            + ", " + (now - movedAt) + " ms after a move, " + (resizedAt == 0 ? "no new screen size" : (now - resizedAt) + " ms after the new screen size"));
        // The release after a miss too: what differs between the two lines is what the press ran into.
        if (pressed || pressMissed) logPointWindows(now, to == null);
        pressMissed = pressed && to == null;
    }

    /** Which windows were asked, from the one under the pointer up to the root. Numbers only: a window's name can be a player's. */
    private void logPointWindows(long now, boolean missed) {
        Pointer pointer = xServer.pointer;
        StringBuilder text = new StringBuilder("X windows at " + pointer.getX() + "," + pointer.getY() + " of " + xServer.screenInfo + ": ");
        for (Window window = pointWindow; window != null; window = window.getParent()) {
            describe(text, window);
            if (window.getParent() != null) text.append(" in ");
        }
        // With a miss, also what lies in the last window it found and did not count as under the pointer.
        for (int i = pointWindow.getChildCount() - 1, left = LOGGED_CHILDREN; missed && i >= 0 && left > 0; i--, left--) {
            describe(text.append("; not hit: "), pointWindow.getChildren().get(i));
        }
        if (change != null) text.append("; last change ").append(changedId).append(' ').append(change).append(' ').append(now - changedAt).append(" ms ago");
        DebugParts.input.line(text.toString());
    }

    private static void describe(StringBuilder text, Window window) {
        text.append(window.id).append(" (").append(window.getWidth()).append('x').append(window.getHeight())
            .append(" at ").append(window.getX()).append(',').append(window.getY()).append(window.attributes.isMapped() ? ", mapped" : ", not mapped")
            .append(", events ").append(Long.toHexString(window.getAllEventMasks().getBits()))
            .append(", held back ").append(Long.toHexString(window.attributes.getDoNotPropagateMask().getBits())).append(')');
    }

    @Override
    public void onPointerButtonRelease(Pointer.Button button) {
        if (xServer.isRelativeMouseMovement()) {
            WinHandler winHandler = xServer.getWinHandler();
            winHandler.mouseEvent(MouseEventFlags.getFlagFor(button, false), 0, 0, 0);
        }
        else {
            // X reports the buttons as they were before the release; Pointer has already cleared this one.
            Bitmask keyButMask = getKeyButMask();
            keyButMask.set(button.flag());
            Window grabWindow = xServer.grabManager.getWindow();
            Window window = getOwnWindow(Event.BUTTON_RELEASE);
            logButton(button, false, window != null ? window : grabWindow, grabWindow != null && !xServer.grabManager.isReleaseWithButtons());

            if (grabWindow != null || window != null) {
                Window eventWindow = window != null ? window : grabWindow;

                short x = xServer.pointer.getX();
                short y = xServer.pointer.getY();
                short[] localPoint = eventWindow.rootPointToLocal(x, y);

                Window child = eventWindow.isAncestorOf(pointWindow) ? pointWindow : null;
                ButtonRelease buttonRelease = new ButtonRelease(button.code(), xServer.windowManager.rootWindow, eventWindow, child, x, y, localPoint[0], localPoint[1], keyButMask);
                sendEvent(window, Event.BUTTON_RELEASE, buttonRelease);
            }

            if (xServer.pointer.getButtonMask().isEmpty() && xServer.grabManager.isReleaseWithButtons()) {
                xServer.grabManager.deactivatePointerGrab();
            }
        }
    }

    @Override
    public void onPointerMove(short x, short y) {
        movedAt = SystemClock.uptimeMillis();
        updatePointWindow();
        Bitmask eventMask = createPointerEventMask();
        Window grabWindow = xServer.grabManager.getWindow();
        Window window = grabWindow == null || xServer.grabManager.isOwnerEvents() ? pointWindow.getAncestorWithEventMask(eventMask) : null;

        if (grabWindow != null || window != null) {
            Window eventWindow = window != null ? window : grabWindow;
            short[] localPoint = eventWindow.rootPointToLocal(x, y);

            Window child = eventWindow.isAncestorOf(pointWindow) ? pointWindow : null;
            sendEvent(window, eventMask, new MotionNotify(false, xServer.windowManager.rootWindow, eventWindow, child, x, y, localPoint[0], localPoint[1], getKeyButMask()));
        }
    }

    @Override
    public void onKeyPress(byte keycode, int keysym, int shiftedKeysym, boolean autoRepeat) {
        // Any new key press ends the previous key's repeat, as on a real keyboard.
        autoRepeatHandler.removeCallbacks(autoRepeatRunnable);

        Window eventWindow = getKeyWindow(Event.KEY_PRESS);
        if (eventWindow == null) {
            logKey(keycode, true, null);
            return;
        }
        Window child = eventWindow.isAncestorOf(pointWindow) ? pointWindow : null;
        if (!keyWindows.containsKey(keycode)) keyWindows.put(keycode, new ArraySet<>());
        if (keyWindows.get(keycode).add(eventWindow)) logKey(keycode, true, eventWindow);

        Bitmask keyButMask = getKeyButMask();
        short x = xServer.pointer.getX();
        short y = xServer.pointer.getY();
        short[] localPoint = eventWindow.rootPointToLocal(x, y);

        if (shiftedKeysym != 0) {
            if (keysym != 0 && !xServer.keyboard.hasKeysyms(keycode, keysym, shiftedKeysym)) {
                xServer.keyboard.setKeysyms(keycode, keysym, shiftedKeysym);
                eventWindow.sendEvent(new MappingNotify(MappingNotify.Request.KEYBOARD, keycode, 1));
            }
        } else if (keysym != 0 && !xServer.keyboard.hasKeysym(keycode, keysym)) {
            xServer.keyboard.setKeysyms(keycode, keysym, keysym);
            eventWindow.sendEvent(new MappingNotify(MappingNotify.Request.KEYBOARD, keycode, 1));
        }

        eventWindow.sendEvent(Event.KEY_PRESS, new KeyPress(keycode, xServer.windowManager.rootWindow, eventWindow, child, x, y, localPoint[0], localPoint[1], keyButMask));

        if (autoRepeat) {
            currentRepeatingKeycode = keycode;
            currentRepeatingKeysym = keysym;
            currentRepeatingShiftedKeysym = shiftedKeysym;
            autoRepeatHandler.postDelayed(autoRepeatRunnable, repeatDelayMs);
        }
    }

    @Override
    public void onKeyRelease(byte keycode) {
        if (keycode == currentRepeatingKeycode) {
            autoRepeatHandler.removeCallbacks(autoRepeatRunnable);
        }

        updatePointWindow();
        // The program that saw the press has to see the release, or it takes the key for held. Wine hides the game's window for some
        // milliseconds after a new size, and by then the focus is on its desktop: another program.
        boolean sent = false;
        ArraySet<Window> pressedIn = keyWindows.remove(keycode);
        if (pressedIn != null) for (Window window : pressedIn) {
            if (xServer.windowManager.getWindow(window.id) != window) continue;
            sendKeyRelease(keycode, window);
            sent = true;
        }
        if (sent) return;

        Window window = getKeyWindow(Event.KEY_RELEASE);
        if (window != null) sendKeyRelease(keycode, window);
        else logKey(keycode, false, null);
    }

    private void sendKeyRelease(byte keycode, Window window) {
        logKey(keycode, false, window);
        Window child = window.isAncestorOf(pointWindow) ? pointWindow : null;
        short x = xServer.pointer.getX();
        short y = xServer.pointer.getY();
        short[] localPoint = window.rootPointToLocal(x, y);
        window.sendEvent(Event.KEY_RELEASE, new KeyRelease(keycode, xServer.windowManager.rootWindow, window, child, x, y, localPoint[0], localPoint[1], getKeyButMask()));
    }

    /** The window that gets keys now, or null. */
    private Window getKeyWindow(int eventId) {
        Window focusedWindow = xServer.windowManager.getFocusedWindow();
        if (focusedWindow == null) return null;
        updatePointWindow();

        Window window = focusedWindow.isAncestorOf(pointWindow) ? pointWindow.getAncestorWithEventId(eventId, focusedWindow) : null;
        if (window == null && focusedWindow.hasEventListenerFor(eventId)) window = focusedWindow;
        return window != null && window.attributes.isEnabled() ? window : null;
    }

    /** Modifiers and F keys only: any other key can be something the player types. */
    private void logKey(byte keycode, boolean pressed, Window to) {
        if (!DebugTimeline.on) return;
        for (XKeycode key : XKeycode.values()) {
            if (key.getId() != keycode) continue;
            if (!Keyboard.isModifier(keycode) && !key.name().matches("KEY_F\\d+")) return;
            Window focus = xServer.windowManager.getFocusedWindow();
            String target = to == null ? "no window" : "window " + to.id + (to.attributes.isMapped() ? "" : " (hidden)");
            DebugParts.input.line("X key " + key.name().substring(4) + (pressed ? " down" : " up") + " to " + target + ", focus " + (focus == null ? "none" : focus.id)
                + ", other modifiers " + Long.toHexString(xServer.keyboard.getModifiersMask().getBits()));
            return;
        }
    }

    private Bitmask createPointerEventMask() {
        Bitmask eventMask = new Bitmask();
        eventMask.set(Event.POINTER_MOTION);

        Bitmask buttonMask = xServer.pointer.getButtonMask();
        if (!buttonMask.isEmpty()) {
            eventMask.set(Event.BUTTON_MOTION);

            if (buttonMask.isSet(Pointer.Button.BUTTON_LEFT.flag())) {
                eventMask.set(Event.BUTTON1_MOTION);
            }
            if (buttonMask.isSet(Pointer.Button.BUTTON_MIDDLE.flag())) {
                eventMask.set(Event.BUTTON2_MOTION);
            }
            if (buttonMask.isSet(Pointer.Button.BUTTON_RIGHT.flag())) {
                eventMask.set(Event.BUTTON3_MOTION);
            }
            if (buttonMask.isSet(Pointer.Button.BUTTON_SCROLL_UP.flag())) {
                eventMask.set(Event.BUTTON4_MOTION);
            }
            if (buttonMask.isSet(Pointer.Button.BUTTON_SCROLL_DOWN.flag())) {
                eventMask.set(Event.BUTTON5_MOTION);
            }
        }
        return eventMask;
    }

    public Bitmask getKeyButMask() {
        Bitmask keyButMask = new Bitmask();
        keyButMask.join(xServer.pointer.getButtonMask());
        keyButMask.join(xServer.keyboard.getModifiersMask());
        return keyButMask;
    }
}
