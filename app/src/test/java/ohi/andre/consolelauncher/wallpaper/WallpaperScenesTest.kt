package ohi.andre.consolelauncher.wallpaper

import ohi.andre.consolelauncher.wallpaper.pixel.BlossomsView
import ohi.andre.consolelauncher.wallpaper.pixel.CircuitView
import ohi.andre.consolelauncher.wallpaper.pixel.CrownShynessView
import ohi.andre.consolelauncher.wallpaper.pixel.HorizonView
import ohi.andre.consolelauncher.wallpaper.pixel.NumeralView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WallpaperScenesTest {
    @Test
    fun theSceneListHasEverySceneOnceWithTheRecommendedFirst() {
        val ordered = WallpaperScenes.ORDERED
        assertEquals(23, ordered.size)
        assertEquals(WallpaperLibrary.SCENES.toSet(), ordered.toSet())
        assertEquals(listOf("blossoms", "night sky", "matrix rain", "topo noise", "clouds", "numeral"), ordered.take(6))
        val rest = ordered.drop(6)
        assertEquals(rest.sorted(), rest)
    }

    @Test
    fun eachSceneDescribesItsOwnLooksInksAndNewButton() {
        assertEquals(BlossomsView.LOOKS, WallpaperScenes.looks(BlossomsView.SCENE))
        assertEquals(listOf("lavender", "sakura", "white plum"), WallpaperScenes.inkExtras(BlossomsView.SCENE))
        assertEquals(listOf(CrownShynessView.FOREST), WallpaperScenes.inkExtras(CrownShynessView.SCENE))
        // Crown shyness has one look, so it offers no look choice.
        assertNull(WallpaperScenes.looks(CrownShynessView.SCENE))
        assertTrue(WallpaperScenes.inkExtras(NumeralView.SCENE).isEmpty())
        for (scene in listOf(BlossomsView.SCENE, CircuitView.SCENE, HorizonView.SCENE, CrownShynessView.SCENE, "topo noise", "bz reaction", "storm"))
            assertNotNull(scene, WallpaperScenes.regrowLabel(scene))
        for (scene in listOf("solid", "clouds", "matrix rain", NumeralView.SCENE)) assertNull(scene, WallpaperScenes.regrowLabel(scene))
    }
}
