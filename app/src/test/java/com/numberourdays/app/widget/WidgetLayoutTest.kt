package com.numberourdays.app.widget

import com.numberourdays.app.R
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

class WidgetLayoutTest {

    private fun resDir(): File {
        val candidates = listOf(File("src/main/res"), File("app/src/main/res"))
        return candidates.firstOrNull { it.isDirectory }
            ?: throw IllegalStateException("res directory not found from cwd=${File("").absolutePath}")
    }

    private fun parseXml(relativePath: String): Element {
        val file = File(resDir(), relativePath)
        assertTrue("Missing XML file ${file.absolutePath}", file.isFile)
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        return doc.documentElement
    }

    private fun collectIds(el: Element, into: MutableSet<String>) {
        val attr = el.getAttribute("android:id")
        if (attr.startsWith("@+id/")) into.add(attr.removePrefix("@+id/"))
        else if (attr.startsWith("@id/")) into.add(attr.removePrefix("@id/"))
        for (i in 0 until el.childNodes.length) {
            val child = el.childNodes.item(i)
            if (child is Element) collectIds(child, into)
        }
    }

    private fun layoutIds(name: String): Set<String> {
        val ids = mutableSetOf<String>()
        collectIds(parseXml("layout/$name.xml"), ids)
        return ids
    }

    private fun dpAttr(el: Element, name: String, defaultValue: Int): Int {
        val raw = el.getAttribute("android:$name")
        if (raw.isBlank()) return defaultValue
        return raw.removeSuffix("dp").trim().toInt()
    }

    private fun reachableLayouts(minW: Int, maxW: Int, minH: Int, maxH: Int, pick: (Int, Int) -> Int): Set<Int> {
        val seen = mutableSetOf<Int>()
        for (w in minW..maxW step 2) {
            for (h in minH..maxH step 2) {
                seen.add(pick(w, h))
            }
        }
        return seen
    }

    @Test
    fun holidayLayouts_allFourReachableWithinDeclaredResizeBounds() {
        val info = parseXml("xml/holiday_widget_info.xml")
        val minW = dpAttr(info, "minResizeWidth", 40)
        val minH = dpAttr(info, "minResizeHeight", 40)
        val maxW = dpAttr(info, "maxResizeWidth", 320)
        val maxH = dpAttr(info, "maxResizeHeight", 180)

        val reachable = reachableLayouts(minW, maxW, minH, maxH) { w, h ->
            WidgetLayoutRules.holidayLayoutFor(w, h)
        }
        assertEquals(
            setOf(
                R.layout.widget_holiday_1x1,
                R.layout.widget_holiday_2x1,
                R.layout.widget_holiday,
                R.layout.widget_holiday_wide,
            ),
            reachable,
        )
    }

    @Test
    fun holidayDpValues_notDividedByDensity_mapToExpectedLayouts() {
        // Typical launcher option sizes on density=2/3 phones (values are already dp):
        assertEquals(R.layout.widget_holiday_1x1, WidgetLayoutRules.holidayLayoutFor(60, 60))
        assertEquals(R.layout.widget_holiday_2x1, WidgetLayoutRules.holidayLayoutFor(120, 70))
        assertEquals(R.layout.widget_holiday_2x1, WidgetLayoutRules.holidayLayoutFor(150, 95))
        assertEquals(R.layout.widget_holiday, WidgetLayoutRules.holidayLayoutFor(140, 140))
        assertEquals(R.layout.widget_holiday, WidgetLayoutRules.holidayLayoutFor(180, 120))
        assertEquals(R.layout.widget_holiday_wide, WidgetLayoutRules.holidayLayoutFor(250, 140))
    }

    @Test
    fun dayCountLayouts_compactAndWide_bothReachable() {
        val info = parseXml("xml/nod_widget_info.xml")
        val minW = dpAttr(info, "minResizeWidth", 80)
        val minH = dpAttr(info, "minResizeHeight", 80)
        val maxW = dpAttr(info, "maxResizeWidth", 360)
        val maxH = dpAttr(info, "maxResizeHeight", 360)

        val reachable = reachableLayouts(minW, maxW, minH, maxH) { w, h ->
            WidgetLayoutRules.dayCountLayoutFor(w, h)
        }
        assertEquals(setOf(R.layout.widget_daycount, R.layout.widget_daycount_wide), reachable)

        assertEquals(R.layout.widget_daycount, WidgetLayoutRules.dayCountLayoutFor(150, 150))
        assertEquals(R.layout.widget_daycount_wide, WidgetLayoutRules.dayCountLayoutFor(260, 150))
    }

    @Test
    fun dayCountLayouts_containEveryViewIdTouchedByReceiver_includingUnit() {
        val required = setOf(
            "widget_root",
            "widget_tag",
            "widget_title",
            "widget_value",
            "widget_meta",
            "widget_unit",
        )
        assertTrue(layoutIds("widget_daycount").containsAll(required))
        assertTrue(layoutIds("widget_daycount_wide").containsAll(required))
    }

    @Test
    fun holidayLayouts_containIdsUsedByEachLayoutBranch() {
        for (name in listOf("widget_holiday", "widget_holiday_2x1", "widget_holiday_wide")) {
            val ids = layoutIds(name)
            assertTrue("$name missing root/title/value", ids.containsAll(setOf("widget_root", "widget_title", "widget_value")))
            assertTrue("$name missing tag/unit", ids.containsAll(setOf("widget_tag", "widget_unit")))
        }
        assertTrue(layoutIds("widget_holiday").contains("widget_meta"))
        assertTrue(layoutIds("widget_holiday_wide").contains("widget_meta"))

        val oneByOne = layoutIds("widget_holiday_1x1")
        // 1x1 branch only sets widget_title and widget_value (plus click on widget_root).
        assertTrue(oneByOne.containsAll(setOf("widget_root", "widget_title", "widget_value")))
    }
}
