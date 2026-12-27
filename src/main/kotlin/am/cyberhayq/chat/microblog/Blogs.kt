package am.cyberhayq.chat.microblog

import eu.siacs.conversations.BuildConfig

/**
 * Whether this build has the blogs: on in debug, off in release and benchmark until they are finished.
 * Off, no screen or setting leads to them and nothing is requested, announced or stored; stored rows stay.
 */
object Blogs {
    @JvmStatic
    var enabled = BuildConfig.DEBUG
}
