package cm.measurex.domain

import org.junit.Assert.*
import org.junit.Test

class DomainTest {
    private fun fails(f: () -> Unit) {
        try { f(); fail("une erreur était attendue") } catch (e: IllegalArgumentException) { assertNotNull(e.message) }
    }

    @Test fun conversions() {
        assertEquals(0.0254, LengthUnit.IN.toMeters(1.0), 1e-12)
        assertEquals(12.0, LengthUnit.IN.fromMeters(LengthUnit.FT.toMeters(1.0)), 1e-9)
        assertEquals(1000.0, LengthUnit.MM.fromMeters(1.0), 1e-9)
        assertEquals(10000.0, Dimension.AREA.fromSi(1.0, LengthUnit.CM), 1e-6)
        assertEquals(1e6, Dimension.VOLUME.fromSi(1.0, LengthUnit.CM), 1e-3)
        for (u in LengthUnit.values()) for (d in Dimension.values()) assertEquals(3.7, d.fromSi(d.toSi(3.7, u), u), 1e-9)
    }

    @Test fun parsingAndFormatting() {
        assertEquals(1.5, Format.parse(" 1,5 ")!!, 0.0)
        assertEquals(1500.25, Format.parse("1 500.25")!!, 0.0)
        assertNull(Format.parse("")); assertNull(Format.parse("abc")); assertNull(Format.parse("NaN")); assertNull(Format.parse("Infinity"))
        assertEquals("1,75 m", Format.value(1.75, Dimension.LENGTH, LengthUnit.M))
        assertEquals("15 m²", Format.value(15.0, Dimension.AREA, LengthUnit.M))
        assertEquals("100", Format.number(100.0))
        assertEquals("0", Format.number(0.0))
        assertEquals("0,000125", Format.number(0.000125))
        assertEquals("0,12 m³", Format.value(0.12, Dimension.VOLUME, LengthUnit.M))
    }

    @Test fun twoPointScale() {
        val m = PlaneMeasure.scale(Pt(0.0, 0.0), Pt(100.0, 0.0), 0.5)
        assertEquals(2.0, PlaneMeasure.length(listOf(m.map(Pt(0.0, 0.0)), m.map(Pt(400.0, 0.0)))), 1e-9)
        fails { PlaneMeasure.scale(Pt(1.0, 1.0), Pt(1.0, 1.0), 1.0) }
        fails { PlaneMeasure.scale(Pt(0.0, 0.0), Pt(10.0, 0.0), 0.0) }
    }

    /** Photo synthétique en perspective : le plan réel est projeté puis retrouvé. */
    private fun project(p: Pt): Pt {
        val w = 0.15 * p.x + 0.35 * p.y + 1.0
        return Pt((900 * p.x + 120 * p.y + 200) / w, (40 * p.x + 700 * p.y + 150) / w)
    }

    @Test fun perspectiveIsCorrected() {
        val corners = listOf(Pt(0.0, 0.0), Pt(0.21, 0.0), Pt(0.21, 0.297), Pt(0.0, 0.297)).map(::project)
        val m = PlaneMeasure.rectangle(corners, 0.21, 0.297)
        val a = Pt(0.4, 0.1); val b = Pt(1.3, 0.8)
        assertEquals(a.distanceTo(b), m.map(project(a)).distanceTo(m.map(project(b))), 1e-6)
        val square = listOf(Pt(0.5, 0.5), Pt(1.5, 0.5), Pt(1.5, 1.5), Pt(0.5, 1.5)).map { m.map(project(it)) }
        assertEquals(1.0, PlaneMeasure.area(square), 1e-6)
        assertEquals(4.0, PlaneMeasure.perimeter(square), 1e-6)
    }

    @Test fun badRectanglesRejected() {
        fails { PlaneMeasure.rectangle(listOf(Pt(0.0, 0.0), Pt(10.0, 10.0), Pt(10.0, 0.0), Pt(0.0, 10.0)), 1.0, 1.0) }
        fails { PlaneMeasure.rectangle(listOf(Pt(0.0, 0.0), Pt(5.0, 0.0), Pt(10.0, 0.0), Pt(0.0, 10.0)), 1.0, 1.0) }
        fails { PlaneMeasure.rectangle(listOf(Pt(0.0, 0.0)), 1.0, 1.0) }
    }

    @Test fun beyondHorizonRejected() {
        val m = PlaneMeasure.rectangle(listOf(Pt(40.0, 50.0), Pt(60.0, 50.0), Pt(90.0, 100.0), Pt(10.0, 100.0)), 1.0, 1.0)
        fails { m.map(Pt(50.0, -50.0)) }
    }

    @Test fun polygons() {
        val l = listOf(Pt(0.0, 0.0), Pt(4.0, 0.0), Pt(4.0, 3.0), Pt(0.0, 3.0))
        assertEquals(12.0, PlaneMeasure.area(l), 1e-9)
        assertEquals(12.0, PlaneMeasure.area(l.asReversed()), 1e-9)
        assertFalse(PlaneMeasure.selfIntersects(l))
        assertTrue(PlaneMeasure.selfIntersects(listOf(l[0], l[2], l[1], l[3])))
    }

    @Test fun sensitivityShrinksWithLargerReference() {
        fun s(refPx: Double) = PlaneMeasure.sensitivity(listOf(Pt(0.0, 0.0), Pt(refPx, 0.0), Pt(0.0, 50.0), Pt(1000.0, 50.0)), 3.0) {
            val m = PlaneMeasure.scale(it[0], it[1], 1.0); m.map(it[2]).distanceTo(m.map(it[3]))
        }!!
        assertTrue(s(50.0) > s(500.0))
    }

    @Test fun clinometer() {
        assertEquals(0.0, Clinometer.elevationDeg(0.0, 9.81, 0.0)!!, 1e-9)
        assertEquals(-90.0, Clinometer.elevationDeg(0.0, 0.0, 9.81)!!, 1e-9)
        assertEquals(-45.0, Clinometer.elevationDeg(0.0, 7.0, 7.0)!!, 1e-9)
        assertEquals(45.0, Clinometer.elevationDeg(0.0, 7.0, -7.0)!!, 1e-9)
        assertNull(Clinometer.elevationDeg(0.0, 0.0, 0.0))
        val d = Clinometer.distance(1.5, -45.0)
        assertEquals(1.5, d, 1e-9)
        assertEquals(3.0, Clinometer.height(1.5, d, 45.0), 1e-9)
        assertEquals(0.75, Clinometer.height(1.5, d, Math.toDegrees(Math.atan(-0.5))), 1e-9)
        val r = Clinometer.distanceRange(1.5, -20.0)
        assertTrue(r.first < Clinometer.distance(1.5, -20.0) && r.second > Clinometer.distance(1.5, -20.0))
        fails { Clinometer.distance(1.5, 10.0) }
        fails { Clinometer.distance(1.5, -1.0) }
        fails { Clinometer.distance(0.0, -30.0) }
        fails { Clinometer.height(1.5, 5.0, -40.0) }
        fails { Clinometer.height(1.5, 5.0, 88.0) }
    }

    private fun calc(i: Int, vararg v: Double) = Calculators.shapes[i].compute(v.toList()).map { it.si }

    @Test fun shapes() {
        assertEquals(listOf(15.0, 16.0), calc(0, 5.0, 3.0))
        assertEquals(6.0, calc(1, 3.0, 4.0, 5.0)[0], 1e-9)
        assertEquals(Math.PI * 4, calc(2, 2.0)[0], 1e-9)
        assertEquals(10.0, calc(3, 6.0, 4.0, 2.0)[0], 1e-9)
        assertEquals(listOf(60.0, 54.0, 20.0, 18.0), calc(4, 5.0, 4.0, 3.0))
        assertEquals(Math.PI * 2, calc(5, 1.0, 2.0)[0], 1e-9)
        assertEquals(4.0 / 3 * Math.PI, calc(6, 1.0)[0], 1e-9)
        assertEquals(Math.PI, calc(7, 1.0, 3.0)[0], 1e-9)
        assertEquals(8.0, calc(8, 2.0, 3.0, 4.0)[0], 1e-9)
        fails { calc(1, 1.0, 1.0, 5.0) }
        fails { calc(0, -1.0, 3.0) }
        fails { calc(0, 1.0) }
    }

    @Test fun detectionSummaries() {
        val l = listOf(Detection("chien", 0.9), Detection("personne", 0.6), Detection("chien", 0.97))
        assertEquals("2 × chien, 1 × personne", Detections.summary(l))
        assertEquals(1, Detections.persons(l))
        assertTrue(Detections.details(l).startsWith("chien : score du modèle 97 %"))
        assertEquals("Aucun objet reconnu", Detections.summary(emptyList()))
    }

    @Test fun paintAndTiles() {
        assertEquals(8.8, Calculators.paintLiters(48.0, 4.0, 2, 10.0, 0.0), 1e-9)
        assertEquals(9.68, Calculators.paintLiters(48.0, 4.0, 2, 10.0, 10.0), 1e-9)
        assertEquals(100L, Calculators.tileCount(25.0, 0.5, 0.5, 0.0))
        assertEquals(110L, Calculators.tileCount(25.0, 0.5, 0.5, 10.0))
        assertEquals(101L, Calculators.tileCount(25.01, 0.5, 0.5, 0.0))
        fails { Calculators.paintLiters(10.0, 10.0, 1, 10.0, 0.0) }
        fails { Calculators.paintLiters(10.0, 0.0, 0, 10.0, 0.0) }
        fails { Calculators.tileCount(10.0, 0.0, 1.0, 0.0) }
    }

    /** Personne de face, bien droite, dans une image 1000 × 2000. */
    private fun standing(change: Map<Int, Pt> = emptyMap(), hidden: Set<Int> = emptySet()): Pose {
        val base = mapOf(11 to Pt(625.0, 500.0), 12 to Pt(375.0, 500.0), 13 to Pt(620.0, 700.0), 14 to Pt(380.0, 700.0),
            15 to Pt(640.0, 900.0), 16 to Pt(360.0, 900.0), 23 to Pt(560.0, 900.0), 24 to Pt(440.0, 900.0),
            25 to Pt(560.0, 1300.0), 26 to Pt(440.0, 1300.0), 27 to Pt(560.0, 1700.0), 28 to Pt(440.0, 1700.0))
        return Pose((0..32).map { i -> Joint(change[i] ?: base[i] ?: Pt(500.0, 300.0), if (i in hidden) 0.1 else 0.99) }, 1000.0, 2000.0)
    }

    @Test fun postureStraight() {
        val p = standing()
        assertEquals(Facing.FRONT, Posture.facing(p))
        assertEquals(0.0, Posture.shoulderTilt(p)!!, 1e-9)
        assertEquals(0.0, Posture.trunkLean(p)!!, 1e-9)
        assertEquals(180.0, Posture.kneeAngle(p, true)!!, 1e-6)
        assertEquals(0.5, Posture.shoulderWidth(p, 500.0)!!, 1e-9)
        assertEquals(1.6, Posture.legLength(p, 500.0)!!, 1e-9)
        assertTrue(Posture.report(p).any { it.startsWith("Épaules : à peu près horizontales") })
    }

    @Test fun postureTiltSidesAndLean() {
        val p = standing(mapOf(11 to Pt(600.0, 480.0), 12 to Pt(400.0, 520.0)))
        assertEquals(Math.toDegrees(Math.atan2(40.0, 200.0)), Posture.shoulderTilt(p)!!, 1e-9)
        assertTrue(Posture.report(p).contains("Épaules : inclinées d'environ 11°, côté gauche de la personne plus haut"))
        val q = standing(mapOf(11 to Pt(700.0, 500.0), 12 to Pt(500.0, 500.0)))
        assertEquals(Math.toDegrees(Math.atan2(100.0, 400.0)), Posture.trunkLean(q)!!, 1e-9)
        assertTrue(Posture.report(q).contains("Tronc : penché d'environ 14° vers la droite de la photo"))
        assertNull(Posture.shoulderWidth(q, 500.0))
    }

    @Test fun postureSideViewAndHiddenPoints() {
        val side = standing(mapOf(11 to Pt(520.0, 500.0), 12 to Pt(480.0, 505.0)))
        assertEquals(Facing.SIDE, Posture.facing(side))
        assertNull(Posture.shoulderTilt(side))
        assertNull(Posture.shoulderWidth(side, 500.0))
        assertNull(Posture.legLength(side, 500.0))
        val half = standing(hidden = setOf(23, 24, 25, 26, 27, 28))
        assertEquals(Facing.UNKNOWN, Posture.facing(half))
        assertNull(Posture.trunkLean(half))
        assertNull(Posture.kneeAngle(half, true))
        assertNull(Posture.shoulderTilt(half))
        val croppedProfile = standing(mapOf(11 to Pt(505.0, 500.0), 12 to Pt(495.0, 505.0)), setOf(23, 24, 25, 26, 27, 28))
        assertFalse(Posture.report(croppedProfile).any { it.startsWith("Épaules :") })
        assertNull(Posture.legLength(half, 500.0))
    }

    @Test fun postureSmallTurnedAndRounded() {
        // même silhouette réduite 10 fois : trop petite pour juger
        val full = standing()
        val tiny = Pose(full.joints.map { Joint(Pt(it.p.x / 10, it.p.y / 10), it.visibility) }, 100.0, 200.0)
        assertEquals(Facing.UNKNOWN, Posture.facing(tiny))
        assertNull(Posture.shoulderTilt(tiny))
        assertNull(Posture.trunkLean(tiny))
        // légèrement tournée (rapport 0,55) : angles décrits, largeur non estimée
        val turned = standing(mapOf(11 to Pt(610.0, 500.0), 12 to Pt(390.0, 500.0)))
        assertEquals(Facing.FRONT, Posture.facing(turned))
        assertNull(Posture.shoulderWidth(turned, 500.0))
        assertEquals("Taille (d'après vos 2 points) : environ 175 cm", Posture.heightLine(1.7312))
        assertTrue(Posture.heightLine(9.0).contains("peu plausible"))
    }

    @Test fun heightPointsMustEncloseTheChosenPerson() {
        val p = standing()
        assertTrue(Posture.enclosesPerson(p, Pt(500.0, 250.0), Pt(500.0, 1760.0)))
        assertTrue(Posture.enclosesPerson(p, Pt(500.0, 1760.0), Pt(500.0, 250.0)))
        assertFalse(Posture.enclosesPerson(p, Pt(950.0, 250.0), Pt(950.0, 1760.0)))   // voisin
        assertFalse(Posture.enclosesPerson(p, Pt(500.0, 800.0), Pt(500.0, 1760.0)))   // pas la tête
        assertFalse(Posture.enclosesPerson(p, Pt(500.0, 250.0), Pt(500.0, 1200.0)))   // pas le sol
        assertFalse(Posture.enclosesPerson(standing(hidden = setOf(27, 28)), Pt(500.0, 250.0), Pt(500.0, 1760.0)))
    }

    @Test fun postureUpsideDownIsNotInterpreted() {
        val flipped = standing(mapOf(11 to Pt(600.0, 900.0), 12 to Pt(400.0, 900.0), 23 to Pt(560.0, 500.0), 24 to Pt(440.0, 500.0)))
        assertTrue(Posture.unusual(flipped))
        assertEquals(1, Posture.report(flipped).size)
        assertEquals(1, Posture.dimensions(flipped, 500.0, 850.0).size)
        assertFalse(Posture.unusual(standing()))
    }

    @Test fun postureOutOfFrameBentKneeAndPlausibility() {
        val out = standing(mapOf(27 to Pt(560.0, 2100.0)))
        assertNull(Posture.kneeAngle(out, true))
        val bent = standing(mapOf(27 to Pt(900.0, 1300.0), 28 to Pt(100.0, 1300.0)))
        assertEquals(90.0, Posture.kneeAngle(bent, true)!!, 1e-6)
        assertNull(Posture.legLength(bent, 500.0))
        val lines = Posture.dimensions(standing(), 500.0, 850.0)
        assertEquals("Taille (d'après vos 2 points) : environ 170 cm", lines[0])
        assertEquals("Écart entre les points d'épaule : environ 50 cm, davantage si la personne est un peu tournée", lines[1])
        assertTrue(lines[2].contains("peu plausible"))
        assertEquals(2, Posture.dimensions(standing(), 500.0, null).size)
    }
}
