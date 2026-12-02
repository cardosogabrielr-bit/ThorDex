package com.gabriel.thordex.data

import android.content.Context
import org.json.JSONObject

/** Conteúdo da página About, lido de assets/about.json (mesmo formato em todos os apps). */
data class AboutInfo(
    val author: String,
    val tagline: String,
    val kofiUrl: String,
    val pixKey: String,
    val pixName: String,
    val pixCity: String,
    val discordUrl: String,
    val apps: List<AppEntry>,
    val appLicenseName: String,
    val appLicenseText: String,
    val thirdParty: List<ThirdParty>,
) {
    data class AppEntry(val id: String, val name: String, val description: String)
    data class ThirdParty(val name: String, val license: String, val url: String)

    companion object {
        fun load(context: Context): AboutInfo {
            val o = JSONObject(context.assets.open("about.json").bufferedReader().use { it.readText() })
            val support = o.optJSONObject("support") ?: JSONObject()
            val community = o.optJSONObject("community") ?: JSONObject()
            val lic = o.optJSONObject("app_license") ?: JSONObject()
            val apps = o.optJSONArray("apps")
            val tp = o.optJSONArray("third_party")
            return AboutInfo(
                author = o.optString("author"),
                tagline = o.optString("tagline"),
                kofiUrl = support.optString("kofi_url").trim(),
                pixKey = support.optString("pix_key").trim(),
                pixName = support.optString("pix_name"),
                pixCity = support.optString("pix_city"),
                discordUrl = community.optString("discord_url").trim(),
                apps = (0 until (apps?.length() ?: 0)).map { i ->
                    val a = apps!!.getJSONObject(i)
                    AppEntry(a.optString("id"), a.optString("name"), a.optString("description"))
                },
                appLicenseName = lic.optString("name"),
                appLicenseText = lic.optString("text"),
                thirdParty = (0 until (tp?.length() ?: 0)).map { i ->
                    val t = tp!!.getJSONObject(i)
                    ThirdParty(t.optString("name"), t.optString("license"), t.optString("url"))
                },
            )
        }
    }
}
