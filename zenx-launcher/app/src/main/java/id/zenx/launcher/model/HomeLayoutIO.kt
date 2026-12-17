/*
 * ZenX Launcher — original gaming launcher.
 * Copyright 2025 ZenX Launcher contributors.
 * Licensed under the Apache License, Version 2.0.
 */
package id.zenx.launcher.model

import org.json.JSONArray
import org.json.JSONObject

/**
 * JSON (de)serialization of the home layout, stored in SharedPreferences.
 *
 * Shape:
 * {"pages":[[{"t":"app","k":"pkg/cls","c":0,"r":0,"cs":1,"rs":1}, ...], ...],
 *  "dock":["pkg/cls", null, ...]}
 */
object HomeLayoutIO {

    private const val TYPE_APP = "app"
    private const val TYPE_DASHBOARD = "dash"
    private const val TYPE_WIDGET = "widget"

    fun toJson(pages: List<List<HomeItem>>, dock: List<String?>): String {
        val root = JSONObject()
        val pagesArr = JSONArray()
        for (page in pages) {
            val pageArr = JSONArray()
            for (item in page) pageArr.put(encode(item))
            pagesArr.put(pageArr)
        }
        root.put("pages", pagesArr)
        root.put("version", 1)
        val dockArr = JSONArray()
        for (key in dock) dockArr.put(key ?: JSONObject.NULL)
        root.put("dock", dockArr)
        return root.toString()
    }

    private fun encode(item: HomeItem): JSONObject {
        val o = JSONObject()
        o.put("c", item.col)
        o.put("r", item.row)
        o.put("cs", item.colSpan)
        o.put("rs", item.rowSpan)
        when (item) {
            is HomeItem.App -> {
                o.put("t", TYPE_APP)
                o.put("k", item.key)
            }
            is HomeItem.Dashboard -> o.put("t", TYPE_DASHBOARD)
            is HomeItem.Widget -> {
                o.put("t", TYPE_WIDGET)
                o.put("host", item.hostId)
                o.put("prov", item.provider)
            }
        }
        return o
    }

    /** Returns null when the stored JSON is missing or corrupt. */
    fun fromJson(json: String?): Pair<List<List<HomeItem>>, List<String?>>? {
        if (json.isNullOrBlank()) return null
        return try {
            val root = JSONObject(json)
            val pagesArr = root.optJSONArray("pages") ?: return null
            val pages = ArrayList<List<HomeItem>>()
            for (i in 0 until pagesArr.length()) {
                val pageArr = pagesArr.optJSONArray(i) ?: continue
                val items = ArrayList<HomeItem>()
                for (j in 0 until pageArr.length()) {
                    decode(pageArr.optJSONObject(j))?.let { items.add(it) }
                }
                pages.add(items)
            }
            val dockArr = root.optJSONArray("dock")
            val dock = ArrayList<String?>()
            if (dockArr != null) {
                for (i in 0 until dockArr.length()) {
                    dock.add(if (dockArr.isNull(i)) null else dockArr.optString(i, null))
                }
            }
            pages to dock
        } catch (t: Throwable) {
            null
        }
    }

    private fun decode(o: JSONObject?): HomeItem? {
        if (o == null) return null
        val col = o.optInt("c", -1)
        val row = o.optInt("r", -1)
        val cs = o.optInt("cs", 1)
        val rs = o.optInt("rs", 1)
        if (col < 0 || row < 0 || cs <= 0 || rs <= 0) return null
        return when (o.optString("t")) {
            TYPE_APP -> HomeItem.App(o.optString("k"), col, row, cs, rs)
            TYPE_DASHBOARD -> HomeItem.Dashboard(col, row, cs, rs)
            TYPE_WIDGET ->
                HomeItem.Widget(
                    o.optInt("host", -1),
                    o.optString("prov"),
                    col, row, cs, rs,
                )
            else -> null
        }
    }
}
