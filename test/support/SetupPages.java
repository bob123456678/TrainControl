package support;

import java.io.IOException;
import org.traincontrol.base.LayoutDiagram;

/** The small pages setups are tested on; `url` is the page's file, or null for a page that is on no disk. */
public final class SetupPages
{
    private SetupPages()
    {
    }

    /** A sensor, two tracks, and a sensor, in a row from 1,1. */
    public static LayoutDiagram run(String url) throws IOException
    {
        LayoutDiagram page = new LayoutDiagram("main", 8, 4, url, null);

        Diagrams.feedback(page, 1, 1, 5, 11);
        Diagrams.straight(page, 2, 1);
        Diagrams.straight(page, 3, 1);
        Diagrams.feedback(page, 4, 1, 6, 12);

        page.setPageId("1");

        return page;
    }

    /**
     * A straight run of track with a sensor at each end and one in the middle: the shape that needs catching is a
     * station with track on both sides whose onward track goes nowhere, which needs somewhere for it to end.
     */
    public static LayoutDiagram deadEndRun(String url) throws IOException
    {
        LayoutDiagram page = new LayoutDiagram("main", 10, 4, url, null);

        Diagrams.feedback(page, 1, 1, 5, 11);
        Diagrams.straight(page, 2, 1);
        Diagrams.straight(page, 3, 1);
        Diagrams.feedback(page, 4, 1, 6, 12);
        Diagrams.straight(page, 5, 1);
        Diagrams.straight(page, 6, 1);
        Diagrams.feedback(page, 7, 1, 7, 13);

        page.setPageId("1");

        return page;
    }

    /**
     * A page whose middle sensor has track on BOTH sides, so a train can arrive at it either way: {@link #run} has only
     * one way in, which leaves nothing to restrict.
     */
    public static LayoutDiagram twoEndedStation(String url) throws IOException
    {
        LayoutDiagram page = new LayoutDiagram("main", 8, 4, url, null);

        Diagrams.feedback(page, 1, 1, 5, 11);
        Diagrams.straight(page, 2, 1);
        Diagrams.feedback(page, 3, 1, 6, 12);
        Diagrams.straight(page, 4, 1);
        Diagrams.feedback(page, 5, 1, 7, 13);

        page.setPageId("1");

        return page;
    }

    /** A sensor and a track at 1,1 of the page `second`, which is on no disk. */
    public static LayoutDiagram secondPage() throws IOException
    {
        LayoutDiagram page = new LayoutDiagram("second", 6, 4, null, null);

        Diagrams.feedback(page, 1, 1, 10, 21);
        Diagrams.straight(page, 2, 1);

        page.setPageId("2");

        return page;
    }
}
