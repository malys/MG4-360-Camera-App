package com.drivehub.kamera.parking;

import static org.junit.Assert.assertEquals;

import java.io.File;
import java.io.IOException;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class GuideScreensTest {
    @Rule public final TemporaryFolder folder = new TemporaryFolder();

    @Test public void picturesTheAppDidNotComeBackFromAreCountedForThisBuildOnly() throws IOException {
        File pending = new File(folder.getRoot(), GuideScreens.PENDING_FILE);
        assertEquals(0, GuideScreens.ended(pending, "0.9.10-malys.9"));
        GuideScreens.begin(pending, "0.9.10-malys.88", "a.jpg");
        GuideScreens.begin(pending, "0.9.10-malys.88", "b.jpg");
        assertEquals(GuideScreens.MAX_ENDED, GuideScreens.ended(pending, "0.9.10-malys.88"));
        assertEquals(0, GuideScreens.ended(pending, "0.9.10-malys.89"));
        assertEquals(0, GuideScreens.ended(pending, "0.9.10-malys.8"));
    }
}
