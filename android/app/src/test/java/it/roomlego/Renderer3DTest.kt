package it.roomlego

import java.nio.ByteBuffer
import org.junit.Assert.*
import org.junit.Test

class Renderer3DTest {
    @Test
    fun selectionCoversEveryPartInMeshOrderAndClearsWithoutChangingVertices() {
        val shape = Geometry(5.0, 3.0)
        val openings = listOf(
            Opening("arch", "W1", 1.0, 1.0, profile = "arch"),
            Opening("window", "W1", 3.0, 1.0, "window"),
            Opening("door", "W2", 1.5, 0.9)
        )
        val desk = shape.defaultFurniture("desk", "desk", "W3")
        val plan = Floorplan("A", "A", "home", "A", "author", shape, openings,
            confirmed = true, furniture = listOf(desk))
        val scene = buildScene3D(listOf(
            Room3D(Placement("A"), plan),
            Room3D(Placement("B"), plan.copy(roomId = "B", openings = emptyList(), furniture = emptyList()))
        ))
        val prepared = PreparedScene(scene)
        val mask = ByteBuffer.allocateDirect(prepared.vertexCount)
        val item = PlanElement.Item("desk")
        val arch = PlanElement.Aperture("arch")
        assertTrue(scene.volumes.count { it.target == item } > 1)
        assertTrue(scene.volumes.count { it.target == arch } > 32)
        val selections = listOf(
            setOf(item),
            setOf(arch, PlanElement.Aperture("door"), PlanElement.Aperture("window"), PlanElement.Wall("W1")),
            emptySet()
        )
        for (selection in selections) {
            mask.clear()
            for (mesh in prepared.meshes) {
                val original = mesh.vertices.duplicate()
                mesh.writeSelection(mask, selection)
                assertEquals(original, mesh.vertices)
            }
            assertEquals(prepared.vertexCount, mask.position())
            mask.flip()
            for (mesh in prepared.meshes) {
                val frames = scene.groups.filter { it.layer == mesh.layer && it.outward == mesh.outward }
                var vertex = 0
                for (frame in frames) {
                    val start = vertex
                    for (block in frame.blocks) {
                        val expected = if (block.target in selection) 255 else 0
                        repeat(30) {
                            assertEquals(expected, mask.get().toInt() and 255)
                            vertex++
                        }
                    }
                    assertEquals(start until vertex, mesh.spans[frame.room])
                }
                assertEquals(mesh.vertexCount, vertex)
            }
        }
    }

    @Test
    fun lightUsesTheSpareByteAndPreservesOriginalRgb() {
        val block = Volume3D(Bounds(0.0, 0.0, 1.0, 1.0), 0.0, 1.0, 0xFFFFFF)
        val vertices = PreparedScene(Scene3D(listOf(block))).meshes.single().vertices
        val lights = List(30) { vertex ->
            val color = vertex * 16 + 12
            val light = vertices.get(color + 3).toInt() and 255
            repeat(3) { assertEquals(light, vertices.get(color + it).toInt() and 255) }
            light
        }
        assertTrue(lights[0] < lights[2])
        assertTrue(lights[8] < lights[2])
        assertTrue(lights.take(24).all { it in 1..254 })
        assertTrue(lights.takeLast(6).all { it == 255 })
    }
}
