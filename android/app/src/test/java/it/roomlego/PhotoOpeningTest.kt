package it.roomlego

import org.junit.Assert.*
import org.junit.Test

class PhotoOpeningTest {
    private val poses = listOf(0.0,90.0,180.0,270.0,350.0,10.0)
    private val data = Metadata("r","b","A", Dimensions(4.0, 4.0), 90.0,
        poses.mapIndexed { i, yaw -> Frame(i,"f$i.jpg",yaw,0.0) })
    private val room = Floorplan("r","s","b","A","user",Geometry(4.0,4.0),emptyList())
    private fun point(i: Int, x: Double) = data.jamb(i, x, .5, .75, room.geometry)!!

    @Test fun clockwiseOffsetsAndUserCanPickEitherSideFirst() {
        for (i in 0..3) {
            val result = room.fromJambs(point(i,.625),point(i,.375),"door")
            assertEquals("W${i+1}",result.wallId)
            assertEquals(2.0,result.offsetM,.00001)
            assertEquals(1.0,result.widthM,.00001)
            assertTrue(result.needsReview)
        }
    }

    @Test fun uncutEdgesFromTwoPhotosAcrossNorth() {
        val w = room.fromJambs(point(4,.5),point(5,.5),"window")
        assertEquals(2.0,w.offsetM,.00001)
        assertEquals(.7053,w.widthM,.0001)
        val after = room.replace(w)
        assertThrows(IllegalArgumentException::class.java) { after.fromJambs(point(4,.5),point(5,.5),"door") }
        val update = after.fromJambs(point(0,.35),point(0,.65),"window",w.id)
        assertEquals(1,after.replace(update).openings.size)
    }

    @Test fun badSelectionsCannotChangePlan() {
        assertNull(data.jamb(6,.5,.5,.7,room.geometry))
        assertNull(data.jamb(1,-.01,.5,.7,room.geometry))
        assertThrows(IllegalArgumentException::class.java) { room.fromJambs(point(0,.5),point(1,.5),"door") }
        assertThrows(IllegalArgumentException::class.java) { room.fromJambs(point(0,.5),point(0,.51),"door") }
    }

    @Test fun lensOffsetAndTiltAreUsed() {
        val camera = data.copy(frames = listOf(Frame(0,"f0.jpg",0.0,-30.0)),calibration = Calibration(1.5,1.3,1.9,.4))
        val jamb = camera.jamb(0,.75,.5,.75,room.geometry)!!
        assertEquals(1.3 + .75 / kotlin.math.cos(Math.PI / 6), jamb.offset,.00001)
    }
}
