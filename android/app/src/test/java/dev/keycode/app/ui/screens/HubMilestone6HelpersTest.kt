package dev.keycode.app.ui.screens

import dev.keycode.app.data.KeyCodeJson
import dev.keycode.app.data.SwarmBoardControl
import dev.keycode.app.data.SwarmBoardPost
import dev.keycode.app.data.SwarmMemberInfo
import dev.keycode.app.data.SwarmPlanData
import dev.keycode.app.data.SwarmPlanThread
import dev.keycode.app.data.SwarmSnapshot
import dev.keycode.app.data.SwarmUpdatedEvent
import dev.keycode.app.data.ThreadSwarmSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HubMilestone6HelpersTest {

    @Test
    fun `buildHubTerminalWsUrl converts http and https cleanly`() {
        assertEquals(
            "wss://dev.local:3888/api/hub/terminals/term-42/ws",
            buildHubTerminalWsUrl("https://dev.local:3888/", "term-42"),
        )
        assertEquals(
            "ws://127.0.0.1:3888/api/hub/terminals/t%201/ws",
            buildHubTerminalWsUrl("http://127.0.0.1:3888", "t 1"),
        )
    }

    @Test
    fun `formatSideQuestionInsertSnippet includes question and answer`() {
        val text = formatSideQuestionInsertSnippet("为什么会死锁？", "因为两把锁获取顺序不一致。")
        assertTrue(text.startsWith("侧聊追问：为什么会死锁？"))
        assertTrue(text.contains("因为两把锁获取顺序不一致。"))
    }

    @Test
    fun `swarm member and workstream status labels map to concise Chinese including stopped`() {
        assertEquals("执行中", formatSwarmMemberStatusLabel("working"))
        assertEquals("待命", formatSwarmMemberStatusLabel("waiting"))
        assertEquals("已暂停", formatSwarmMemberStatusLabel("stopped"))
        assertEquals("已结束", formatSwarmMemberStatusLabel("killed"))
        assertEquals("额度受限", formatSwarmMemberStatusLabel("quota"))
        assertEquals("疑似卡住", formatSwarmMemberStatusLabel("stuck"))
        assertEquals("报错", formatSwarmMemberStatusLabel("error"))
        assertEquals("进行中", formatWorkstreamStateLabel("active"))
        assertEquals("受阻", formatWorkstreamStateLabel("blocked"))
        assertEquals("已暂停", formatWorkstreamStateLabel("stopped"))
    }

    @Test
    fun `board control summary, tags, seq refs, channel mentions and screenshots resolve with fallback`() {
        val controlPost = SwarmBoardPost(
            seq = 3,
            agent = "coordinator",
            control = SwarmBoardControl(op = "create", channel = "ui", topic = "frontend layout"),
        )
        assertEquals("coordinator 创建了频道 #ui · frontend layout", formatSwarmControlSummary(controlPost))

        val post = SwarmBoardPost(
            seq = 9,
            agent = "web-swarm",
            channel = "ui",
            text = "@coordinator @#daemon [done] Fixed #4 and #7.\nScreenshot: /brain/c1/after.png | Fixed header overlap",
        )
        assertEquals(listOf("done"), resolvePostTags(post))
        assertEquals(listOf(4, 7), resolvePostSeqRefs(post))
        assertEquals(listOf("daemon"), resolvePostChannelMentions(post))

        val snap = SwarmSnapshot(
            found = true,
            members = listOf(
                SwarmMemberInfo(name = "coordinator", role = "coordinator", status = "waiting"),
                SwarmMemberInfo(name = "monitor", role = "monitor", isRoleWorker = true, status = "waiting"),
                SwarmMemberInfo(name = "web-swarm", role = "worker", status = "working"),
                SwarmMemberInfo(name = "android-swarm", role = "worker", status = "stopped"),
                SwarmMemberInfo(name = "old-worker", role = "worker", status = "killed", killed = true),
            ),
            plan = SwarmPlanData(
                goalTitle = "Swarm Parity",
                goalLine = "Upgrade daemon, web, and android",
                tasks = mapOf("web-swarm" to "Web board", "android-swarm" to "Android sheet"),
                threads = listOf(
                    SwarmPlanThread(id = "t1", title = "Clients", goal = "Upgrade clients", status = "active", tasks = listOf("web-swarm", "android-swarm")),
                ),
            ),
            posts = listOf(
                SwarmBoardPost(seq = 1, agent = "coordinator", channel = "main", text = "Kickoff"),
                post,
            ),
        )

        assertEquals(2, resolveSwarmLiveWorkerTotal(snap))
        val channels = resolveSwarmChannelList(snap)
        assertEquals(listOf("main", "ui"), channels.map { it.name })
        val shots = resolveSwarmTimelineScreenshots(snap)
        assertEquals(1, shots.size)
        assertEquals("after.png", shots[0].fileName)
        assertEquals("Fixed header overlap", shots[0].caption)
        val ws = resolveSwarmOverviewWorkstreams(snap)
        assertEquals(1, ws.size)
        assertEquals("Clients", ws[0].title)
    }

    @Test
    fun `resilient KeyCodeJson decodes SwarmSnapshot and SwarmUpdatedEvent with nulls and unknown keys`() {
        val rawSnapshot = """
            {
              "found": true,
              "title": null,
              "headSeq": 12,
              "workingCount": 2,
              "stoppedCount": 1,
              "totalWorkers": 4,
              "closed": false,
              "needsYou": true,
              "futureField": {"nested": 123},
              "members": [
                {"name": "android-swarm", "conversationId": "c1", "status": "working", "updatedAtMs": 1798807351774.7695},
                {"name": "web-swarm", "conversationId": "c2", "status": "waiting", "updatedAtMs": null}
              ],
              "channels": [{"name": "ui", "topic": null, "archived": false, "postCount": 5}],
              "posts": [{"seq": 12, "agent": "android-swarm", "text": "[done] ok", "channel": null, "timeMs": 1798807374113.392, "tags": ["done"]}]
            }
        """.trimIndent()
        val parsed = KeyCodeJson.instance.decodeFromString(SwarmSnapshot.serializer(), rawSnapshot)
        assertTrue(parsed.found)
        assertEquals("", parsed.title)
        assertEquals(4, resolveSwarmLiveWorkerTotal(parsed))
        assertTrue(parsed.needsYou)
        assertFalse(parsed.closed)
        assertEquals(1798807351774L, parsed.members[0].updatedAtMs)
        assertEquals(null, parsed.members[1].updatedAtMs)
        assertEquals(1, parsed.channels.size)
        assertEquals("main", parsed.posts[0].channel)
        assertEquals(1798807374113L, parsed.posts[0].timeMs)

        val rawRecent = """
            {"swarms": [{"coordinatorConvId": "9ca2cae4", "title": "Live Swarm", "headSeq": 14, "memberCount": 6, "workingCount": 2, "updatedAtMs": 1798807479856.0708}]}
        """.trimIndent()
        val recentParsed = KeyCodeJson.instance.decodeFromString(dev.keycode.app.data.SwarmsListResponse.serializer(), rawRecent)
        assertEquals(1, recentParsed.swarms.size)
        assertEquals(1798807479856L, recentParsed.swarms[0].updatedAtMs)

        val rawEvent = """
            {
              "threadId": "thr-1",
              "headSeq": 13,
              "updatedAtMs": 1798807479855.9,
              "summary": {
                "title": "Upgrade",
                "active": true,
                "workingCount": 2,
                "totalWorkers": 3,
                "stallAlert": true,
                "updatedAtMs": 1798807479855.5,
                "activeWorkers": ["web-swarm", "android-swarm"]
              }
            }
        """.trimIndent()
        val event = KeyCodeJson.instance.decodeFromString(SwarmUpdatedEvent.serializer(), rawEvent)
        assertEquals("thr-1", event.threadId)
        assertEquals(1798807479855L, event.updatedAtMs)
        assertNotNull(event.summary)
        val summary: ThreadSwarmSummary = event.summary!!
        assertEquals(3, summary.effectiveTotalWorkers)
        assertEquals(1798807479855L, summary.updatedAtMs)
        assertTrue(summary.hasAlert)
    }

    @Test
    fun `resolveSwarmTranscriptFallbackId prefers conversationId over roster name for v0_11 fallback`() {
        assertEquals(
            "23fdb306-bdd2-415f-a6d3-ccc89341c4c4",
            dev.keycode.app.data.resolveSwarmTranscriptFallbackId(
                memberKey = "verifier",
                fallbackConversationId = "23fdb306-bdd2-415f-a6d3-ccc89341c4c4",
            ),
        )
        assertEquals(
            "23fdb306-bdd2-415f-a6d3-ccc89341c4c4",
            dev.keycode.app.data.resolveSwarmTranscriptFallbackId(
                memberKey = "23fdb306-bdd2-415f-a6d3-ccc89341c4c4",
                fallbackConversationId = null,
            ),
        )
        assertEquals(
            "v2/realm/actor/hint/leaf",
            dev.keycode.app.data.resolveSwarmTranscriptFallbackId(
                memberKey = "v2/realm/actor/hint/leaf",
                fallbackConversationId = "",
            ),
        )
        assertEquals(
            null,
            dev.keycode.app.data.resolveSwarmTranscriptFallbackId(
                memberKey = "verifier",
                fallbackConversationId = null,
            ),
        )
    }

    @Test
    fun `swarm subtitle avoids 0_0 running when closed and parser ignores code spans and prose tags`() {
        val closedSnap = SwarmSnapshot(
            found = true,
            headSeq = 38,
            workingCount = 0,
            waitingCount = 0,
            totalWorkers = 0,
            closed = true,
            members = listOf(
                SwarmMemberInfo(name = "coordinator", role = "coordinator", status = "waiting"),
                SwarmMemberInfo(name = "monitor", role = "monitor", isRoleWorker = true, status = "waiting"),
                SwarmMemberInfo(name = "android-swarm", role = "worker", status = "killed", killed = true),
            ),
        )
        assertEquals("共 3 成员 · 公告 #38", formatSwarmSheetHeaderSubtitle(closedSnap, 0))

        val activeSnap = closedSnap.copy(workingCount = 1, waitingCount = 1, totalWorkers = 2, closed = false)
        assertEquals("1/2 运行中 · 1 待命 · 公告 #38", formatSwarmSheetHeaderSubtitle(activeSnap, 2))

        val stallPost = SwarmBoardPost(
            seq = 35,
            agent = "monitor",
            text = "@coordinator [stall] #34 (crash-auditor's [done] at 23:41) is unanswered; check `[blocked]` and `@#channel`.",
        )
        assertEquals(listOf("stall"), resolvePostTags(stallPost))
        assertEquals(emptyList<String>(), resolvePostChannelMentions(stallPost))
        assertEquals(listOf(34), resolvePostSeqRefs(stallPost))

        val noisySnap = closedSnap.copy(
            posts = listOf(
                SwarmBoardPost(
                    seq = 20,
                    agent = "android-swarm",
                    text = "@coordinator [done] Fixed `@Immutable` and `@#channel`.",
                    mentions = listOf("coordinator", "immutable", "mention"),
                    channelMentions = listOf("channel"),
                ),
            ),
        )
        val filterOpts = buildSwarmMentionFilterOptions(noisySnap, resolveSwarmChannelList(noisySnap))
        assertEquals(listOf("coordinator"), filterOpts)

        val readStep = dev.keycode.app.data.AgySubagentStep(
            kind = "tool",
            toolName = "read_file",
            toolArgs = "/home/hina/projects/keycode/HubSwarmBoardSheet.kt",
            text = "954-1119 行",
            status = "done",
        )
        val parsedTool = parseSubagentToolStep(readStep)
        assertEquals("…/keycode/HubSwarmBoardSheet.kt", parsedTool.argBadge)
        val detail = resolveSwarmToolExpandableDetail(readStep, parsedTool)
        assertNotNull(detail)
        assertTrue(detail!!.contains("HubSwarmBoardSheet.kt"))

        val mentionOptions = listOf("android-swarm", "coordinator", "crash-auditor", "#ops")
        assertEquals(0, resolveSwarmMentionFilterChipIndex(null, mentionOptions))
        assertEquals(2, resolveSwarmMentionFilterChipIndex("coordinator", mentionOptions))
        assertEquals(3, resolveSwarmMentionFilterChipIndex("Crash-Auditor", mentionOptions))
        assertEquals(4, resolveSwarmMentionFilterChipIndex("#ops", mentionOptions))
        assertEquals(0, resolveSwarmMentionFilterChipIndex("unknown", mentionOptions))

        val switcherMembers = listOf(
            SwarmMemberInfo(name = "coordinator", role = "coordinator", status = "waiting", conversationId = "conv-coord"),
            SwarmMemberInfo(name = "monitor", role = "worker", status = "waiting", conversationId = "conv-mon"),
            SwarmMemberInfo(name = "web-swarm", role = "worker", status = "killed", conversationId = "conv-web"),
        )
        assertEquals(0, resolveSwarmMemberSwitcherIndex("coordinator", switcherMembers))
        assertEquals(2, resolveSwarmMemberSwitcherIndex("Web-Swarm", switcherMembers))
        assertEquals(2, resolveSwarmMemberSwitcherIndex("conv-web", switcherMembers))
        assertEquals(-1, resolveSwarmMemberSwitcherIndex("ghost", switcherMembers))
    }
}
