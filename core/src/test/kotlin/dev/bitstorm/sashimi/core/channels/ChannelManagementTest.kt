package dev.bitstorm.sashimi.core.channels

import dev.bitstorm.sashimi.core.lists.StubServer
import dev.bitstorm.sashimi.core.lists.inlineClient
import dev.bitstorm.sashimi.core.network.JellyfinError
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val MANAGE = "/VirtualChannels/Manage"
private const val MEMBERSHIP = "GET $MANAGE/Membership"

private fun managed(
    id: String,
    name: String = "Channel $id",
    added: String = "",
    logo: String? = null,
) = """{"Id":"$id","Name":"$name","Logo":${logo?.let { "\"$it\"" }},"IsScheduled":false,""" +
    """"Dayparts":[{"Index":0,"Name":"All day","AddedItems":[$added]}]}"""

private const val SHOW = """{"Id":"s1","Name":"Lantern House","Type":"Series","ProductionYear":2018}"""

@OptIn(ExperimentalCoroutinesApi::class)
class ChannelManagementTest {
    private val server = StubServer()
    private val client = inlineClient(server)
    private val isAdmin = MutableStateFlow(true)
    private var refused = 0
    private val title = ChannelTitle("s1", "Lantern House")

    private fun TestScope.management() =
        ChannelManagement(client, backgroundScope, isAdmin, onNotAdmin = {
            refused++
            isAdmin.value = false
        })

    private fun has(vararg channels: String) {
        server.routes["GET $MANAGE"] = 200 to channels.joinToString(prefix = "[", postfix = "]")
    }

    private fun airs(state: String) {
        server.routes[MEMBERSHIP] = 200 to """[{"ChannelId":"a","DaypartIndex":0,"State":"$state","RuleSummary":null}]"""
    }

    @Test
    fun `it is offered to an administrator of a server whose plugin has it`() =
        runTest {
            has()
            val management = management()
            runCurrent()
            assertFalse("before anybody asked", management.isOffered.value)
            management.check()
            runCurrent()
            assertTrue(management.isOffered.value)
            isAdmin.value = false
            runCurrent()
            assertFalse(management.isOffered.value)
            isAdmin.value = true
            management.clear()
            runCurrent()
            assertFalse("another server", management.isOffered.value)
        }

    @Test
    fun `nobody else is asked about, and an older plugin or none has nothing to offer`() =
        runTest {
            isAdmin.value = false
            val management = management()
            management.check()
            assertEquals(emptyList<Any>(), server.seen)
            isAdmin.value = true
            management.check()
            runCurrent()
            assertFalse(management.isOffered.value)
        }

    @Test
    fun `a refusal ends it, a server that fails is asked again`() =
        runTest {
            server.routes["GET $MANAGE"] = 503 to ""
            val management = management()
            val error = runCatching { management.check() }.exceptionOrNull()
            assertEquals(503, (error as? JellyfinError.HttpError)?.statusCode)
            server.routes["GET $MANAGE"] = 403 to ""
            management.check()
            assertEquals(1, refused)
            runCurrent()
            assertFalse(management.isOffered.value)
        }

    @Test
    fun `a title goes on and comes off, by the server's word`() =
        runTest {
            has(managed("a"))
            airs("None")
            val editor = management().editor(title)
            editor.load()
            assertEquals(
                "itemId=s1",
                server
                    .calls(MEMBERSHIP)
                    .single()
                    .call
                    .substringAfter('?'),
            )
            server.routes["POST $MANAGE/a/Items"] = 200 to managed("a", added = SHOW)
            airs("Added")
            assertTrue(editor.toggle(editor.choice()))
            assertEquals("""{"ItemId":"s1"}""", server.calls("POST").single().body)
            assertEquals(TitleOnAir.ADDED, editor.choice().onAir)
            assertEquals(
                1,
                editor.state.value.channels
                    .single()
                    .addedCount,
            )

            server.routes["DELETE $MANAGE/a/Items/s1"] = 200 to managed("a")
            airs("None")
            assertTrue(editor.toggle(editor.choice()))
            assertEquals("DELETE $MANAGE/a/Items/s1?daypartIndex=0", server.calls("DELETE").single().call)
            assertEquals(TitleOnAir.NOT, editor.choice().onAir)
        }

    @Test
    fun `what a rule airs can't be changed here`() =
        runTest {
            has(managed("a"))
            airs("ViaRule")
            val editor = management().editor(title)
            editor.load()
            assertFalse(editor.toggle(editor.choice()))
            assertEquals(emptyList<Any>(), server.seen.filterNot { it.call.startsWith("GET") })
        }

    @Test
    fun `where a title airs is looked at again once the server has planned the day`() =
        runTest {
            has(managed("a"))
            airs("None")
            val editor = management().editor(title)
            editor.load()
            server.routes["POST $MANAGE/a/Items"] = 200 to managed("a", added = SHOW)
            editor.toggle(editor.choice())
            airs("Added")
            advanceTimeBy(5_001)
            runCurrent()
            assertEquals(TitleOnAir.ADDED, editor.choice().onAir)
        }

    @Test
    fun `a new channel begins with the title, and only sends what there is`() =
        runTest {
            has()
            airs("None")
            server.routes["POST $MANAGE"] = 201 to managed("a", "Late Films", SHOW)
            val editor = management().editor(title)
            editor.load()
            assertNull(editor.create("  ", null))
            assertEquals("Late Films", editor.create(" Late Films ", "film")?.name)
            assertEquals("""{"Name":"Late Films","Logo":"film","SeedItemId":"s1"}""", server.calls("POST").single().body)
            assertEquals(
                listOf("a"),
                editor.state.value.channels
                    .map { it.id },
            )
        }

    @Test
    fun `a name and a logo are changed one at a time, and no logo is an empty one`() =
        runTest {
            has(managed("a", "Late Films", logo = "film"))
            server.routes["PATCH $MANAGE/a"] = 200 to managed("a", "Night Films")
            val editor = management().editor()
            editor.load()
            editor.rename("a", "Late Films")
            editor.setLogo("a", "film")
            assertEquals("nothing to change", 0, server.calls("PATCH").size)
            editor.rename("a", " Night Films ")
            assertEquals(
                "Night Films",
                editor.state.value
                    .channel("a")
                    ?.name,
            )
            server.routes["PATCH $MANAGE/a"] = 200 to managed("a", "Night Films", logo = "film")
            editor.setLogo("a", "film")
            editor.setLogo("a", null)
            assertEquals(
                listOf("""{"Name":"Night Films"}""", """{"Logo":"film"}""", """{"Logo":""}"""),
                server.calls("PATCH").map { it.body },
            )
        }

    @Test
    fun `a deleted channel goes, and whatever shows channels hears of it, twice`() =
        runTest {
            has(managed("a"), managed("b"))
            server.routes["DELETE $MANAGE/a"] = 204 to ""
            val management = management()
            val deleted = mutableListOf<String>()
            var changes = 0
            backgroundScope.launch { management.deleted.collect { deleted += it } }
            backgroundScope.launch { management.changes.collect { changes++ } }
            val editor = management.editor()
            editor.load()
            runCurrent()
            assertTrue(editor.delete("a"))
            runCurrent()
            assertEquals(
                listOf("b"),
                editor.state.value.channels
                    .map { it.id },
            )
            assertEquals(listOf("a"), deleted)
            assertEquals(1, changes)
            advanceTimeBy(35_001)
            runCurrent()
            assertEquals("the guide has been planned again", 2, changes)
        }

    @Test
    fun `a change that fails says why, once, and shows what the server has`() =
        runTest {
            has(managed("a"))
            val editor = management().editor()
            editor.load()
            server.routes["DELETE $MANAGE/a/Items/s1"] = 404 to """{"title":"Not Found","detail":"It comes from a rule."}"""
            has(managed("a", "Renamed elsewhere"))
            assertFalse(editor.remove("a", ManagedTitle("s1", "Lantern House", "Series"), 0))
            assertEquals("never sent twice", 1, server.calls("DELETE").size)
            assertEquals(ChannelTrouble.InItsWords("It comes from a rule."), editor.state.value.failure)
            assertEquals(
                "Renamed elsewhere",
                editor.state.value.channels
                    .single()
                    .name,
            )
            assertFalse(editor.state.value.isWorking)
            editor.failureSeen()
            assertNull(editor.state.value.failure)
        }

    @Test
    fun `an administrator no longer one is told so, and is offered nothing`() =
        runTest {
            has(managed("a"))
            val management = management()
            management.check()
            val editor = management.editor()
            editor.load()
            server.routes["DELETE $MANAGE/a"] = 403 to ""
            editor.delete("a")
            runCurrent()
            assertEquals(ChannelTrouble.NotAdmin, editor.state.value.failure)
            assertFalse(management.isOffered.value)
        }

    @Test
    fun `without an answer there is a reason, and trying again brings the channels`() =
        runTest {
            server.unreachable += "GET $MANAGE"
            val editor = management().editor()
            editor.load()
            assertTrue(editor.state.value.cannotLoad is ChannelTrouble.Server)
            assertFalse(editor.state.value.isLoading)
            server.unreachable.clear()
            has(managed("a"))
            editor.load()
            assertNull(editor.state.value.cannotLoad)
            assertEquals(1, editor.state.value.channels.size)
        }

    @Test
    fun `logos are asked for once, and a server without them has none`() =
        runTest {
            val editor = management().editor()
            editor.loadLogos()
            assertEquals(emptyList<String>(), editor.state.value.logos)
            server.routes["GET /VirtualChannels/Logos"] = 200 to """["film","kitchen"]"""
            editor.loadLogos()
            editor.loadLogos()
            assertEquals(listOf("film", "kitchen"), editor.state.value.logos)
            assertEquals(2, server.calls("GET /VirtualChannels/Logos").size)
            assertEquals("http://stub.local/VirtualChannels/Logos/film", client.channelLogoUrl("film"))
        }

    private fun ChannelEditor.choice() =
        checkNotNull(
            state.value.choices
                .single()
                .single,
        )
}
