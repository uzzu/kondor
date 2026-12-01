package co.uzzu.kondor.cli

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.findOrSetObject
import com.github.ajalt.clikt.core.parse
import com.github.ajalt.clikt.core.subcommands
import com.github.ajalt.clikt.parameters.options.option
import kotlin.test.Test
import kotlin.test.assertEquals

class MainTest {
    /** Records the site directory the way `build` and `serve` work it out. */
    private class Probe : CliktCommand(name = "probe") {
        private val source by option("-s", "--source")
        private val global by findOrSetObject { GlobalOptions() }
        var site: String? = null

        override fun run() {
            site = siteSource(source, global).toString()
        }
    }

    private fun site(vararg args: String): String? {
        val probe = Probe()
        KondorCommand().subcommands(probe).parse(args.toList())
        return probe.site
    }

    @Test
    fun sourceCanComeBeforeOrAfterTheCommand() {
        assertEquals("site", site("-s", "site", "probe"))
        assertEquals("site", site("probe", "-s", "site"))
        assertEquals("own", site("-s", "site", "probe", "--source", "own"))
        assertEquals(".", site("probe"))
    }
}
