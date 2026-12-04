/*
 * Yumeiro — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.notify

import com.shintopc.cinova.R

/**
 * Official CINOVA project and developer links. Plain https links open in the matching app or browser.
 */
object SocialLinks {
    class Link(val id: String, val label: String, val handle: String, val url: String, val icon: Int)

    const val HANDLE = "shintopc"

    /** CINOVA's official project links on GitHub. */
    val cinova: List<Link> = listOf(
        Link("repo", "GitHub", "shintopc/CINOVA", "https://github.com/shintopc/CINOVA", R.drawable.ic_brand_github),
        Link("releases", "Releases", "Latest APKs", "https://github.com/shintopc/CINOVA/releases", R.drawable.ic_brand_github),
    )

    /** The developer's own account (About › Developer). */
    val developer: List<Link> = listOf(
        Link("github", "GitHub", "@shintopc", "https://github.com/shintopc", R.drawable.ic_brand_github),
    )
}
