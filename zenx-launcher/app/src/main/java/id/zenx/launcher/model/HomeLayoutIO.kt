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
 * Shape (v2):
 * {"version":2,
 *  "pages":[[{"t":"app","k":"pkg/cls","c":0,"r":0,"cs":1,"rs":1}, ...], ...],
 *  "dock":["pkg/cls", null, ...],
 *  "folders":{"f1":["pkg/cls", ...]},
 *  "titles":{"f1":"Games"}}
 *
 * v1 documents (no folders/titles) still load unchanged.
 */
object HomeLayoutIO {

    private const val TYPE_APP = "app"
    private const val TYPE_DASHBOARD = "dash"
    private const val TYPE_WIDGET = "widget"
    private const val TYPE_FOLDER = "folder"

    /** The parsed layout snapshot. */
    data class Snapshot(
        val pages: List<List<HomeItem>>,
        val dock: List<String?>,
        val folders: Map<String, List<String>>,
        val titles: Map<String, String>,
    )

    fun toJson(
        pages: List<List<HomeItem>>,
        dock: List<String?>,
        folders: Map<String, List<String>>,
        titles: Map<String, String>,
    ): String {
        val root = JSONObject()
        val pagesArr = JSONArray()
        for (page in pages) {
            val pageArr = JSONArray()
            for (item in page) pageArr.put(encode(item))
            pagesArr.put(pageArr)
        }
        root.put("pages", pagesArr)
        root.put("version", 2)
        val dockArr = JSONArray()
        for (key in dock) dockArr.put(key ?: JSONObject.NULL)
        root.put("dock", dockArr)
        val foldersObj = JSONObject()
        for ((id, keys) in folders) {
            val arr = JSONArray()
            for (key in keys) arr.put(key)
            foldersObj.put(id, arr)
        }
        root.put("folders", foldersObj)
        val titlesObj = JSONObject()
        for ((id, title) in titles) titlesObj.put(id, title)
        root.put("titles", titlesObj)
        return root.toString()
    }

    /** Returns null when the stored JSON is missing or corrupt. */
    fun fromJson(json: String?): Snapshot? {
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
                    dock.add(if (dockArr.isNull(i)) null else dockArr.optString(i))
                }
            }
            val folders = LinkedHashMap<String, List<String>>()
            val foldersObj = root.optJSONObject("folders")
            if (foldersObj != null) {
                for (id in foldersObj.keys()) {
                    val arr = foldersObj.optJSONArray(id) ?: continue
                    val keys = ArrayList<String>()
                    for (i in 0 until arr.length()) keys.add(arr.optString(i))
                    folders[id] = keys
                }
            }
            val titles = LinkedHashMap<String, String>()
            val titlesObj = root.optJSONObject("titles")
            if (titlesObj != null) {
                for (id in titlesObj.keys()) {
                    titles[id] = titlesObj.optString(id)
                }
            }
            Snapshot(pages, dock, folders, titles)
        } catch (t: Throwable) {
            null
        }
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
            is HomeItem.Folder -> {
                o.put("t", TYPE_FOLDER)
                o.put("id", item.id)
            }
            is HomeItem.Widget -> {
                o.put("t", TYPE_WIDGET)
                o.put("host", item.hostId)
                o.put("prov", item.provider)
            }
        }
        return o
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
            TYPE_FOLDER -> HomeItem.Folder(o.optString("id"), col, row, cs, rs)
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
