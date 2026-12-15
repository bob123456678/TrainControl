package org.traincontrol.automationui;

import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.traincontrol.automationui.TileGraph.Landing;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts.Route;
import org.traincontrol.automationui.TilePorts.Side;

/** A session's captions: the squares that show a station's name, which are drawn, and placing them. */
public final class SetupCaptions
{
    private final AutonomySession owner;

    SetupCaptions(AutonomySession owner)
    {
        this.owner = owner;
    }

    /** A snapshot of one page's captions, caption square to station square. */
    public Map<TileKey, TileKey> captionsOnPage(String page)
    {
        Map<TileKey, TileKey> out = new LinkedHashMap<>();

        if (page == null) return out;

        for (Map.Entry<TileKey, TileKey> caption : owner.store.getCaptions().entrySet())
        {
            if (page.equals(caption.getKey().getPage())) out.put(caption.getKey(), caption.getValue());
        }

        return out;
    }

    /**
     * Every station some square of some page shows the name of, excluded pages included (exclusion stops routing, not
     * drawing).  Stations only: a caption kept for a non-station labels nothing.
     */
    public Set<TileKey> getLabelledStationTiles()
    {
        Set<TileKey> out = new LinkedHashSet<>();

        for (TileKey station : owner.store.getCaptions().values())
        {
            if (station != null && owner.store.isStation(station)) out.add(station);
        }

        return out;
    }
    /** Whether a station shows its name on no square, so a caption can go on without moving one (MT-116). */
    public boolean lacksACaption(TileKey tile)
    {
        return owner.store.isStation(tile) && !getLabelledStationTiles().contains(tile);
    }

    /**
     * The station a caption on this square is about; null when that square is not a station now.  A demoted station's
     * caption is kept but not drawn, for the moves and deletes that must carry or forget it.
     */
    public TileKey getCaptionTarget(TileKey captionTile)
    {
        TileKey station = owner.store.getCaptionTarget(captionTile);

        return station != null && owner.store.isStation(station) ? station : null;
    }

    /** Every caption square of this station, drawn or kept (`getCaptionTarget` says which); possibly none. */
    public Set<TileKey> captionsFor(TileKey stationTile)
    {
        return owner.store.captionsFor(stationTile);
    }

    /** Every caption on the layout, as the square it is drawn on to the sensor it is about. */
    public Map<TileKey, TileKey> getCaptions()
    {
        return owner.store.getCaptions();
    }

    /**
     * Whether the diagram draws the caption on this square: the one rule for drawing and the setup check (MT-337).
     * Once PER PAGE: one on the station's own square gives way to one beside it on the same page.  Not on a page that
     * hides captions, and not for an unnamed station switched off.
     */
    public boolean isCaptionDrawn(TileKey where)
    {
        TileKey station = getCaptionTarget(where);

        if (station == null || !onAPageThatDrawsCaptions(where) || isUnnamedAndSwitchedOff(station)) return false;

        if (!station.equals(where)) return true;

        for (TileKey elsewhere : captionsFor(station))
        {
            if (!station.equals(elsewhere) && station.getPage().equals(elsewhere.getPage())) return false;
        }

        return true;
    }

    private boolean isUnnamedAndSwitchedOff(TileKey station)
    {
        if (!Boolean.FALSE.equals(owner.stations().getPointProperty(station, "active"))) return false;

        String named = owner.store.getPointName(station);

        return named == null || named.trim().isEmpty();
    }

    /**
     * Whether the running diagram draws this square, where a caption can be seen: only what its components cover (a
     * caption is not one).  False for a page this session does not have.
     */
    public boolean isInTheDrawnArea(TileKey square)
    {
        LayoutDiagram page = owner.pageOf(square);

        return page != null && page.isDrawnWhenRunning(square.getX(), square.getY());
    }

    private boolean onAPageThatDrawsCaptions(TileKey square)
    {
        // Stale page objects cannot say a page is gone (`pagesStale`)
        return (owner.pagesStale || owner.pageOf(square) != null) && !owner.store.getExcludedPages().contains(square.getPage());
    }

    /** The squares the diagram draws a station's name on (`isCaptionDrawn`). */
    public List<TileKey> drawnCaptionsFor(TileKey station)
    {
        List<TileKey> drawn = new ArrayList<>();

        for (TileKey where : captionsFor(station))
        {
            if (isCaptionDrawn(where)) drawn.add(where);
        }

        return drawn;
    }

    /** Shows a station's name on a square (`stationTile` null clears the square). */
    public void setCaption(TileKey captionTile, TileKey stationTile)
    {
        // One caption per station PER PAGE, decided here for every door: moved on the new square's page, added on a
        // page with none, kept on others.  Cleared first, so re-setting the same square is not a clear-then-set.
        if (stationTile != null) clearCaptions(stationTile, captionTile);

        owner.store.setCaption(captionTile, stationTile);
        owner.touched();
    }

    /**
     * Forgets the captions of a square deleted from the diagram: the one on it (an emptied square keeps its caption)
     * and every one naming it.  Returns true when something was forgotten.
     */
    public boolean forgetCaptionsAt(TileKey tile)
    {
        if (tile == null) return false;

        boolean any = false;

        if (owner.store.getCaptionTarget(tile) != null)
        {
            owner.store.setCaption(tile, null);
            any = true;
        }

        for (TileKey where : new LinkedHashSet<>(captionsFor(tile)))
        {
            owner.store.setCaption(where, null);
            any = true;
        }

        if (any) owner.touched();

        return any;
    }

    /** Moves a station's caption with a dragged tile; true when a caption actually moved. */
    public boolean moveCaption(TileKey from, TileKey to)
    {
        if (from == null || to == null || from.equals(to)) return false;

        TileKey station = owner.store.getCaptionTarget(from);

        if (station == null) return false;

        owner.store.setCaption(from, null);

        setCaption(to, station);

        return true;
    }

    /**
     * Puts an uncaptioned station's name where it is readable: plain track beside it, else an empty square beside it,
     * else the sensor; never over somebody's caption.  Returns what happened, so a caller can say why nothing did.
     */
    public String placeCaption(TileKey tile)
    {
        // The authored name: a new station has only the reducer's coordinate name, worse than no caption.
        String name = owner.store.getPointName(tile);

        if (name == null || name.trim().isEmpty()) return "autosetup.ui.labelNotNamedYet";

        // Already shown on this page: MOVED, the old one cleared only once a new place is found; other pages' stay
        // (OB-341).

        LayoutDiagram page = owner.pageOf(tile);

        if (page == null || owner.graph == null) return "autosetup.ui.labelNoDiagram";

        LayoutDiagramComponent here = page.getComponent(tile.getX(), tile.getY());

        if (here == null) return "autosetup.ui.labelNoDiagram";

        // Below for a station lying north-south, left for one lying east-west, then the other three
        List<Side> sides = labelSides(tile);

        for (Side side : sides)
        {
            TileKey at = tile.beside(side);

            if (!connects(tile, side, at)) continue;

            LayoutDiagramComponent next = page.getComponent(at.getX(), at.getY());

            if (next == null || next.hasLabel() || next.isFeedback()) continue;

            if (owner.store.getCaptionTarget(at) != null) continue;

            // Straight through, not of type STRAIGHT: a signal or uncoupler is plain line with a fitting.
            if (!runsStraightThrough(next)) continue;

            setCaption(at, tile);

            return null;
        }

        // Then an empty square beside it; nothing is added to the diagram.
        for (Side side : sides)
        {
            TileKey at = tile.beside(side);

            // Inside what the running diagram draws: getComponent is null off the edge as on a blank square.
            if (!page.isDrawnWhenRunning(at.getX(), at.getY())) continue;

            if (page.getComponent(at.getX(), at.getY()) != null) continue;

            if (owner.store.getCaptionTarget(at) != null) continue;

            setCaption(at, tile);

            return null;
        }

        if (!here.hasLabel())
        {
            setCaption(tile, tile);

            return null;
        }

        return "autosetup.ui.labelNoRoom";
    }

    /**
     * Forgets this station's captions on the page of `except`, keeping other pages'.  Called only once somewhere new is
     * found, or a failed placement would remove the name that was there.
     */
    private void clearCaptions(TileKey station, TileKey except)
    {
        for (TileKey where : new LinkedHashSet<>(captionsFor(station)))
        {
            if (where.equals(except) || !where.getPage().equals(except.getPage())) continue;

            owner.store.setCaption(where, null);
        }
    }

    boolean isCaptionedOnPage(TileKey station, String page)
    {
        for (TileKey where : captionsFor(station))
        {
            if (where.getPage().equals(page)) return true;
        }

        return false;
    }

    /** Whether leaving this square by that side lands on that one: connected, not merely adjacent. */
    private boolean connects(TileKey tile, Side side, TileKey to)
    {
        if (owner.graph == null) return false;

        TileGraph.Landing landing = owner.graph.landing(tile, side);

        return landing != null && to.equals(landing.getTile());
    }

    private boolean runsStraightThrough(LayoutDiagramComponent component)
    {
        List<Route> routes = TilePorts.ports(component.getType(),
            component.getOrientation(), 0);

        if (routes.size() != 1) return false;

        Route route = routes.get(0);

        return route.getA() != null && route.getB() != null
            && route.getA() == route.getB().opposite();
    }

    /** The sides to try, best first: below for a station lying north-south, left for one lying east-west. */
    private List<Side> labelSides(TileKey tile)
    {
        boolean vertical = false;

        // Asked of the graph, not ports(): a triggered sensor reports state 1, past its one state, and would show no
        // track.
        for (Route route : owner.graph.getRoutes(tile).values())
        {
            if (route.touches(Side.N) && route.touches(Side.S)) vertical = true;
        }

        return vertical ? Arrays.asList(Side.S, Side.N, Side.W, Side.E) : Arrays.asList(Side.W, Side.E, Side.S, Side.N);
    }
}
