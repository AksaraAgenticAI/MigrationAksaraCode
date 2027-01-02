/* SPDX-License-Identifier: GPL-3.0-or-later */
package org.schabi.newpipe.aksara

import android.content.Context
import android.util.AttributeSet
import com.google.android.material.tabs.TabLayout

/** The tabs of a channel and of a video, with the ink and the touch of Aksara. */
class AksaraTabLayout(context: Context, attrs: AttributeSet?) : TabLayout(context, attrs) {
    init { AksaraNativeInk.tabs(this) }

    override fun addTab(tab: Tab, position: Int, setSelected: Boolean) {
        super.addTab(tab, position, setSelected)
        AksaraNativeInk.tabTouch(tab.view)
    }
}
