package com.winlator.xserver;

import android.graphics.Rect;

import app.gamenative.wow.debug.DebugParts;
import app.gamenative.wow.debug.DebugTimeline;

import com.winlator.xserver.events.Event;
import com.winlator.xserver.events.PointerWindowEvent;

public class GrabManager implements WindowManager.OnWindowModificationListener {
    private Window window;
    private Window confineToWindow;
    private boolean ownerEvents;
    private boolean releaseWithButtons;
    private EventListener eventListener;
    private final XServer xServer;

    public GrabManager(XServer xServer) {
        this.xServer = xServer;
        xServer.windowManager.addOnWindowModificationListener(this);
    }

    @Override
    public void onUnmapWindow(Window window) {
        if (window != null && window.getMapState() != Window.MapState.VIEWABLE) {
            deactivatePointerGrab();
        }
    }

    public Window getWindow() {
        return window;
    }

    public boolean isOwnerEvents() {
        return ownerEvents;
    }

    public boolean isReleaseWithButtons() {
        return releaseWithButtons;
    }

    public EventListener getEventListener() {
        return eventListener;
    }

    public XClient getClient() {
        return eventListener != null ? eventListener.client : null;
    }

    public Rect getConfinementBounds() {
        if (confineToWindow == null) return null;
        return confineToWindow.getAbsoluteBounds();
    }

    public void deactivatePointerGrab() {
        if (window != null) {
            if (!releaseWithButtons) log("let go of");
            xServer.inputDeviceManager.sendEnterLeaveNotify(window, xServer.inputDeviceManager.getPointWindow(), PointerWindowEvent.Mode.UNGRAB);
            window = null;
            eventListener = null;
            confineToWindow = null;
        }
    }

    private void activatePointerGrab(Window window, EventListener eventListener, boolean ownerEvents, boolean releaseWithButtons, Window confineToWindow) {
        if (this.window == null) {
            xServer.inputDeviceManager.sendEnterLeaveNotify(xServer.inputDeviceManager.getPointWindow(), window, PointerWindowEvent.Mode.GRAB);
        }
        this.window = window;
        this.releaseWithButtons = releaseWithButtons;
        this.ownerEvents = ownerEvents;
        this.eventListener = eventListener;
        this.confineToWindow = confineToWindow;
    }

    public void activatePointerGrab(Window window, boolean ownerEvents, Bitmask eventMask, XClient client, Window confineToWindow) {
        activatePointerGrab(window, new EventListener(client, eventMask), ownerEvents, false, confineToWindow);
        log("grabbed for");
    }

    public void activatePointerGrab(Window window) {
        EventListener eventListener = window.getButtonPressListener();
        activatePointerGrab(window, eventListener, eventListener.isInterestedIn(Event.OWNER_GRAB_BUTTON), true, null);
    }

    // Wine does this when the game keeps the pointer inside a rectangle.
    private void log(String what) {
        if (DebugTimeline.on) DebugParts.input.line("X pointer " + what + " window " + window.id + " (" + window.getWidth() + "x" + window.getHeight() + ")");
    }
}
