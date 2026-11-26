package app.jaecoo.extension.cluster;

import static org.junit.Assert.assertEquals;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.Test;

public class HideStateTest {

    private static final int VISIBLE = 0;
    private static final int INVISIBLE = 4;
    private static final int GONE = 8;

    private static final class FakeNode {
        int visibility;
        int setCalls;

        FakeNode(int visibility) {
            this.visibility = visibility;
        }
    }

    private static final HideState.Access<FakeNode> ACCESS = new HideState.Access<FakeNode>() {
        @Override
        public int visibility(FakeNode view) {
            return view.visibility;
        }

        @Override
        public void setVisibility(FakeNode view, int visibility) {
            view.setCalls++;
            view.visibility = visibility;
        }
    };

    private static HideState<FakeNode> newState() {
        return new HideState<>(ACCESS);
    }

    private static Map<String, List<FakeNode>> nodes(Object... idThenNodes) {
        Map<String, List<FakeNode>> map = new HashMap<>();
        String id = null;
        for (Object o : idThenNodes) {
            if (o instanceof String) {
                id = (String) o;
                map.put(id, new ArrayList<FakeNode>());
            } else {
                map.get(id).add((FakeNode) o);
            }
        }
        return map;
    }

    @Test
    public void hidesListedViewsOnSecondaryDisplay() {
        FakeNode speed = new FakeNode(VISIBLE);
        newState().apply(true, nodes("Speedometer", speed));
        assertEquals(GONE, speed.visibility);
    }

    @Test
    public void restoresWhenWindowMovesToDefaultDisplay() {
        FakeNode shown = new FakeNode(VISIBLE);
        FakeNode invisible = new FakeNode(INVISIBLE);
        HideState<FakeNode> state = newState();
        state.apply(true, nodes("a", shown, "b", invisible));
        assertEquals(GONE, shown.visibility);
        assertEquals(GONE, invisible.visibility);
        state.apply(false, nodes("a", shown, "b", invisible));
        assertEquals(VISIBLE, shown.visibility);
        assertEquals(INVISIBLE, invisible.visibility);
    }

    @Test
    public void skipsUnknownIds() {
        FakeNode report = new FakeNode(VISIBLE);
        Map<String, List<FakeNode>> map = nodes("mainReportButtonContainer", report);
        map.put("notInThisVersion", Collections.<FakeNode>emptyList());
        newState().apply(true, map);
        assertEquals(GONE, report.visibility);
    }

    @Test
    public void hidesReplacementViewWithSameId() {
        FakeNode first = new FakeNode(VISIBLE);
        FakeNode replacement = new FakeNode(VISIBLE);
        HideState<FakeNode> state = newState();
        state.apply(true, nodes("alerterFrame", first));
        state.apply(true, nodes("alerterFrame", replacement));
        assertEquals(GONE, replacement.visibility);
        state.apply(false, nodes("alerterFrame", replacement));
        assertEquals(VISIBLE, replacement.visibility);
    }

    @Test
    public void rehidesAfterAppShowsViewAgain() {
        FakeNode speed = new FakeNode(INVISIBLE);
        HideState<FakeNode> state = newState();
        state.apply(true, nodes("Speedometer", speed));
        speed.visibility = VISIBLE; // the app shows it again by itself
        state.apply(true, nodes("Speedometer", speed));
        assertEquals(GONE, speed.visibility);
        state.apply(false, nodes("Speedometer", speed));
        // The app showed it on the cluster, so it stays shown when the window is back.
        assertEquals(VISIBLE, speed.visibility);
    }

    @Test
    public void viewTheAppShowsOnTheClusterStaysShownAfterReturn() {
        FakeNode endButton = new FakeNode(GONE); // hidden by the app before navigation
        HideState<FakeNode> state = newState();
        state.apply(true, nodes("imgEndNavButton", endButton));
        endButton.visibility = VISIBLE; // navigation starts, the app shows the button
        state.apply(true, nodes("imgEndNavButton", endButton));
        assertEquals(GONE, endButton.visibility);
        state.apply(false, nodes("imgEndNavButton", endButton));
        assertEquals(VISIBLE, endButton.visibility);
    }

    @Test
    public void doesNotTouchAlreadyHiddenView() {
        FakeNode gone = new FakeNode(GONE);
        HideState<FakeNode> state = newState();
        state.apply(true, nodes("dragHandle", gone));
        state.apply(true, nodes("dragHandle", gone));
        assertEquals(0, gone.setCalls);
        state.apply(false, nodes("dragHandle", gone));
        assertEquals(GONE, gone.visibility);
    }

    @Test
    public void doesNothingOnDefaultDisplayWhenNothingWasHidden() {
        FakeNode speed = new FakeNode(VISIBLE);
        newState().apply(false, nodes("Speedometer", speed));
        assertEquals(VISIBLE, speed.visibility);
        assertEquals(0, speed.setCalls);
    }

    @Test
    public void onlyAffectsWindowsOnSecondaryDisplay() {
        FakeNode onCluster = new FakeNode(VISIBLE);
        FakeNode onCentre = new FakeNode(VISIBLE);
        newState().apply(true, nodes("Speedometer", onCluster));
        newState().apply(false, nodes("Speedometer", onCentre));
        assertEquals(GONE, onCluster.visibility);
        assertEquals(VISIBLE, onCentre.visibility);
    }

    @Test
    public void flatIterableOverloadHidesAndRestoresCleanly() {
        FakeNode a = new FakeNode(VISIBLE);
        FakeNode b = new FakeNode(INVISIBLE);
        List<FakeNode> flat = new ArrayList<>();
        flat.add(a);
        flat.add(b);
        HideState<FakeNode> state = newState();
        state.apply(true, flat);
        assertEquals(GONE, a.visibility);
        assertEquals(GONE, b.visibility);
        state.restoreAll();
        assertEquals(VISIBLE, a.visibility);
        assertEquals(INVISIBLE, b.visibility);
        // Second restoreAll is a no-op with zero extra setVisibility calls.
        int callsA = a.setCalls;
        state.restoreAll();
        assertEquals(callsA, a.setCalls);
    }
}
