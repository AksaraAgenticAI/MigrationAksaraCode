package my.aksara.nativeapp.feature.explore

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import kotlin.math.abs

class WorldNavigationTest {
    @Test fun strictCoordinateSubsetDoesNotGuess(){
        assertEquals(WorldCoordinate(3.139,101.687),WorldCoordinates.parse("3.139, 101.687"))
        assertEquals(WorldCoordinate(40.0,-74.0),WorldCoordinates.parse("W 74, N 40"))
        assertEquals(WorldCoordinate(40.5,-74.25),WorldCoordinates.parse("40°30'N, 74°15'W"))
        assertEquals(WorldCoordinate(3.139,101.687),WorldCoordinates.parse("geo:3.139,101.687;crs=wgs84"))
        assertEquals(WorldCoordinate(-12.5,33.0),WorldCoordinates.parse("-12.5 33"))
        for(bad in listOf("12junk,34","12.3.4,56","-40N,74W","20N,30S","91,0","0,181","90°1'N,0","40°60'N,74W","geo:40,74,20","geo:40,74;u=20","geo:40,74?x=1","geo:40,74;crs=foo","1e2,1","40N 50N")){
            assertNull(bad,WorldCoordinates.parse(bad))
        }
    }

    @Test fun projectionRoundTripAntimeridianAndScreenPicking(){
        val camera=WorldCamera(WorldCoordinate(12.0,179.0),2.0)
        val point=WorldCoordinate(13.0,-179.0)
        val projected=requireNotNull(camera.project(point,800f,650f))
        val back=requireNotNull(camera.unproject(projected,800f,650f))
        assertEquals(point.lat,back.lat,1e-4)
        assertTrue(abs(WorldCamera.wrap(point.lon-back.lon))<1e-4)
        assertNull(camera.project(WorldCoordinate(-12.0,-1.0),800f,650f))
        assertNull(WorldCamera(WorldCoordinate(0.0,0.0)).unproject(WorldCamera.Pixel(1f,1f),800f,650f))
        val quake=ExploreEngines.Event("Across 180",point.lat,point.lon,4.5,10,id="a")
        val hidden=ExploreEngines.Event("Back",-12.0,-1.0,5.0,10,id="b")
        assertEquals(quake,camera.nearestEvent(listOf(hidden,quake),projected,800f,650f,12f))
        assertNull(camera.nearestEvent(listOf(hidden),projected,800f,650f,12f))
        val flat=camera.copy(globe=false)
        val flatPixel=requireNotNull(flat.project(point,800f,650f))
        assertTrue(flatPixel.x>400&&flatPixel.x<430)
        val recovered=requireNotNull(flat.unproject(flatPixel,800f,650f))
        assertEquals(point.lat,recovered.lat,1e-4)
        assertTrue(abs(WorldCamera.wrap(point.lon-recovered.lon))<1e-4)
    }

    @Test fun gesturesAreBoundedAndResetPreservesCentre(){
        val camera=WorldCamera(WorldCoordinate(89.0,179.0))
        val moved=camera.moved(-100f,200f,300f,300f)
        assertEquals(90.0,moved.center.lat,0.0)
        assertTrue(moved.center.lon in -180.0..180.0)
        assertEquals(8.0,moved.magnified(100f).zoom,0.0)
        assertEquals(1.0,moved.magnified(.001f).zoom,0.0)
        assertEquals(moved.center,moved.magnified(8f).reset().center)
        assertEquals(moved,moved.magnified(Float.NaN))
    }

    @Test fun offlineSearchRanksAndNearbyUsesWrappedDistance(){
        val a=WorldPlaces.Place("Example",WorldCoordinate(0.0,-179.9),0,10)
        val b=WorldPlaces.Place("Example Town",WorldCoordinate(0.0,179.92),2,14)
        val c=WorldPlaces.Place("Other",WorldCoordinate(0.0,170.0),0,14)
        val list=listOf(c,b,a)
        assertEquals(listOf(a,b),WorldPlaces.search(list,"example"))
        assertEquals(a,WorldPlaces.near(list,WorldCoordinate(0.0,179.9),60.0))
        assertNull(WorldPlaces.near(list,WorldCoordinate(50.0,0.0),1.0))
        assertEquals(7342,actualPlaces().size)
        assertTrue(WorldPlaces.search(actualPlaces(),"Kuala Lumpur").any{it.name=="Kuala Lumpur"})
    }
    private fun actualPlaces():List<WorldPlaces.Place>{
        val path=listOf(
            File("src/main/assets/world/populated_places.json"),
            File("android-native/app/src/main/assets/world/populated_places.json")
        ).first{it.isFile}
        return WorldPlaces.parse(path.readText())
    }
}
