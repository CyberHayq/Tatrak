package am.cyberhayq.chat.microblog

/**
 * Whether the app has the blogs. Off (only in tests now), no screen or setting leads to them and nothing is
 * requested, announced or stored; stored rows stay.
 */
object Blogs {
    @JvmStatic
    var enabled = true
}
