package com.aimbuddy

/** Where the project lives on GitHub: the page the app links to, and the place it updates itself and its models from. */
object Project {
    // This fork lives here; the app checks this repository for models and updates.
    const val OWNER = "hunterklewan"
    const val REPOSITORY = "aimring-th"
    const val BRANCH = "master"

    // The original project this fork is based on. Its licence requires a visible credit and a link.
    const val ORIGINAL_OWNER = "1337Xcode"
    const val ORIGINAL_REPOSITORY = "AimBuddy"
    const val ORIGINAL_URL = "https://github.com/$ORIGINAL_OWNER/$ORIGINAL_REPOSITORY"

    const val URL = "https://github.com/$OWNER/$REPOSITORY"
    const val LICENSE_URL = "$URL/blob/$BRANCH/LICENSE"

    /** The guide to getting Shizuku running, for a phone that does not have it yet. */
    const val SHIZUKU_GUIDE_URL = "$URL/blob/$BRANCH/docs/ShizukuSetup.md"

    /** The project's published releases, which the app reads to see whether there is a newer version. */
    const val RELEASES_URL = "https://api.github.com/repos/$OWNER/$REPOSITORY/releases?per_page=10"

    /** The page of those releases, where a person downloads one by hand. */
    const val RELEASES_PAGE_URL = "$URL/releases"

    /** Where the model store's files are served from: the project's `model` folder. */
    const val STORE_URL = "https://raw.githubusercontent.com/$OWNER/$REPOSITORY/$BRANCH/model"
}
