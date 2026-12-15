package org.pecha.app.core.deeplink

/** Records what a link did to the navigation, as a back stack. */
class FakeNavigation : DeepLinkNavigation {
    val stack = mutableListOf("/home")
    var tab: Int? = null

    override fun go(location: String) {
        stack.clear()
        stack += location
    }

    override fun push(location: String) {
        stack += location
    }

    override fun selectTab(index: Int) {
        tab = index
    }

    val top get() = stack.last()
}
