package com.github.recloudstream.testplugins // Keep this matching the folder name!

import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class HotphimNasPlugin: Plugin() {
    override fun load() {
        registerMainAPI(HotphimNasProvider())
    }
}
