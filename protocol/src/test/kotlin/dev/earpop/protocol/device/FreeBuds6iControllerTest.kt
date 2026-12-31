package dev.earpop.protocol.device

import dev.earpop.protocol.command.EarSide
import dev.earpop.protocol.command.EqPreset
import dev.earpop.protocol.command.FindSide
import dev.earpop.protocol.command.FindStatus
import dev.earpop.protocol.command.Gestures6i
import dev.earpop.protocol.command.HostAction
import dev.earpop.protocol.command.NoiseLevel
import dev.earpop.protocol.command.NoiseMode
import dev.earpop.protocol.command.NoiseState
import dev.earpop.protocol.command.TapKind
import dev.earpop.protocol.command.TransparencySubMode
import dev.earpop.protocol.session.SppClient
import dev.earpop.protocol.toHex
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FreeBuds6iControllerTest {
    private class Ctx(
        val device: Fake6iDevice,
        val controller: FreeBuds6iController,
    )

    private fun test(block: suspend Ctx.() -> Unit) {
        runBlocking {
            val device = Fake6iDevice()
            val spp = SppClient(device, requestTimeoutMillis = 150, maxAttempts = 1)
            spp.connect()
            try {
                Ctx(device, FreeBuds6iController(spp)).block()
            } finally {
                spp.close()
            }
        }
    }

    private fun Fake6iDevice.rawRequests(): List<String> = requests.map { it.toFrame().toHex() }

    @Test
    fun `noise from off to deep sends transition then target and confirms readback`() =
        test {
            device.noise = NoiseState(NoiseMode.OFF, 0)
            val result = controller.setNoiseState(NoiseState(NoiseMode.CANCELLATION, NoiseLevel.DEEP.code))
            assertTrue(result is CommandResult.Ok)
            assertEquals(NoiseState(NoiseMode.CANCELLATION, NoiseLevel.DEEP.code), device.noise)
            val frames = device.rawRequests()
            assertEquals(
                listOf(
                    "5A0005002B2A0100427E",
                    "5A0007002B04010201FFFFEC",
                    "5A0007002B0401020102C15E",
                    "5A0005002B2A0100427E",
                ),
                frames,
            )
        }

    @Test
    fun `noise already at target performs only the read`() =
        test {
            device.noise = NoiseState(NoiseMode.CANCELLATION, NoiseLevel.LIGHT.code)
            val result = controller.setNoiseState(NoiseState(NoiseMode.CANCELLATION, NoiseLevel.LIGHT.code))
            assertTrue(result is CommandResult.Ok)
            assertEquals(listOf("5A0005002B2A0100427E"), device.rawRequests())
        }

    @Test
    fun `noise rejected write is rolled back to previous state`() =
        test {
            device.noise = NoiseState(NoiseMode.CANCELLATION, NoiseLevel.LIGHT.code)
            device.rejectNextWriteOnce = true
            val result = controller.setNoiseState(NoiseState(NoiseMode.CANCELLATION, NoiseLevel.DEEP.code))
            assertTrue(result is CommandResult.Rejected)
            assertEquals(100003L, (result as CommandResult.Rejected).status)
            assertEquals(NoiseState(NoiseMode.CANCELLATION, NoiseLevel.LIGHT.code), device.noise)
            assertTrue("rollback write missing", device.rawRequests().contains("5A0007002B0401020101F13D"))
        }

    @Test
    fun `noise acknowledged but not applied fails readback and rolls back`() =
        test {
            device.noise = NoiseState(NoiseMode.CANCELLATION, NoiseLevel.LIGHT.code)
            device.ackWithoutApplyOnce = true
            val result = controller.setNoiseState(NoiseState(NoiseMode.CANCELLATION, NoiseLevel.DEEP.code))
            assertEquals(CommandResult.Malformed, result)
            assertEquals(NoiseState(NoiseMode.CANCELLATION, NoiseLevel.LIGHT.code), device.noise)
        }

    @Test
    fun `noise write without reply reports NoReply and restores previous state`() =
        test {
            device.noise = NoiseState(NoiseMode.TRANSPARENCY, TransparencySubMode.STANDARD.code)
            device.ignoreNextWriteOnce = true
            val result =
                controller.setNoiseState(NoiseState(NoiseMode.TRANSPARENCY, TransparencySubMode.VOICE.code))
            assertEquals(CommandResult.NoReply, result)
            assertEquals(NoiseState(NoiseMode.TRANSPARENCY, TransparencySubMode.STANDARD.code), device.noise)
        }

    @Test
    fun `transparency voice switch inside the active mode has no transition frame`() =
        test {
            device.noise = NoiseState(NoiseMode.TRANSPARENCY, TransparencySubMode.STANDARD.code)
            val result =
                controller.setNoiseState(NoiseState(NoiseMode.TRANSPARENCY, TransparencySubMode.VOICE.code))
            assertTrue(result is CommandResult.Ok)
            assertEquals(NoiseState(NoiseMode.TRANSPARENCY, TransparencySubMode.VOICE.code), device.noise)
            val frames = device.rawRequests()
            assertTrue(frames.contains("5A0007002B0401020201A46E"))
            assertTrue(!frames.contains("5A0007002B04010202FFAABF"))
        }

    @Test
    fun `noise off write works from cancellation`() =
        test {
            device.noise = NoiseState(NoiseMode.CANCELLATION, NoiseLevel.ADAPTIVE.code)
            val result = controller.setNoiseState(NoiseState(NoiseMode.OFF, 0))
            assertTrue(result is CommandResult.Ok)
            assertEquals(NoiseState(NoiseMode.OFF, 0), device.noise)
            assertTrue(device.rawRequests().contains("5A0007002B0401020000D22D"))
        }

    @Test
    fun `equalizer built in selection writes captured frame and confirms`() =
        test {
            val result = controller.selectBuiltInPreset(0x02)
            assertTrue(result is CommandResult.Ok)
            assertEquals(0x02, device.eq.selectedId)
            assertTrue(device.rawRequests().contains("5A0006002B490101021F79"))
            val frames = device.rawRequests()
            assertEquals("5A0005002B4A02008C46", frames.first())
            assertEquals("5A0005002B4A02008C46", frames.last())
        }

    @Test
    fun `equalizer custom save uses captured frame then can be selected`() =
        test {
            val gains = listOf(40, 20, 10, 0, 10, 35, 25, 0, 10, 20)
            val save = controller.saveCustomPreset(0x64, "全频校准", gains)
            assertTrue(save is CommandResult.Ok)
            assertEquals(0x64, device.eq.selectedId)
            assertEquals(
                gains,
                device.eq.customPresets
                    .single { it.id == 0x64 }
                    .gains,
            )
            assertTrue(
                device.rawRequests().contains(
                    "5A0026002B4901016402010A050101030A28140A000A2319000A14040CE585A8E9A291E6A0A1E58786A9A9",
                ),
            )
            assertTrue(controller.selectBuiltInPreset(0x01) is CommandResult.Ok)
            assertTrue(controller.selectCustomPreset(0x64) is CommandResult.Ok)
            assertEquals(0x64, device.eq.selectedId)
        }

    @Test
    fun `equalizer curve preset reuses free slot and later reuses existing preset`() =
        test {
            val symphony = listOf(15, 15, 10, -5, 15, 25, 15, -5, 50, 45)
            val first = controller.applyCurvePreset("古典交响", symphony)
            assertTrue(first is CommandResult.Ok)
            assertEquals(0x64, device.eq.selectedId)
            assertEquals(
                symphony,
                device.eq.customPresets
                    .single { it.id == 0x64 }
                    .gains,
            )

            assertTrue(controller.selectBuiltInPreset(0x01) is CommandResult.Ok)
            val writesBefore = device.requests.count { it.id.service == 0x2B && it.id.command == 0x49 }
            val second = controller.applyCurvePreset("古典交响", symphony)
            assertTrue(second is CommandResult.Ok)
            assertEquals(0x64, device.eq.selectedId)
            val writesAfter = device.requests.count { it.id.service == 0x2B && it.id.command == 0x49 }
            assertEquals(writesBefore + 1, writesAfter)
        }

    @Test
    fun `equalizer curve preset overwrites oldest slot when all custom slots are full`() =
        test {
            val symphony = listOf(15, 15, 10, -5, 15, 25, 15, -5, 50, 45)
            device.eq =
                device.eq.copy(
                    customPresets =
                        listOf(
                            EqPreset(0x64, "我的音效 1", List(10) { 1 }),
                            EqPreset(0x65, "自定义 2", List(10) { 2 }),
                            EqPreset(0x66, "Hi-Fi 现场", listOf(-5, 20, 30, 10, 0, 0, -25, -10, 10, 0)),
                        ),
                )
            val result = controller.applyCurvePreset("古典交响", symphony)
            assertTrue(result is CommandResult.Ok)
            assertEquals(0x64, device.eq.selectedId)
            assertEquals(
                "古典交响",
                device.eq.customPresets
                    .single { it.id == 0x64 }
                    .name,
            )
            assertEquals(
                symphony,
                device.eq.customPresets
                    .single { it.id == 0x64 }
                    .gains,
            )
            assertEquals(3, device.eq.customPresets.size)
        }

    @Test
    fun `equalizer curve preset overwrites same named slot in place`() =
        test {
            val oldGains = List(10) { 5 }
            val symphony = listOf(15, 15, 10, -5, 15, 25, 15, -5, 50, 45)
            device.eq =
                device.eq.copy(
                    customPresets =
                        listOf(
                            EqPreset(0x64, "我的音效 1", List(10) { 1 }),
                            EqPreset(0x65, "古典交响", oldGains),
                            EqPreset(0x66, "Hi-Fi 现场", listOf(-5, 20, 30, 10, 0, 0, -25, -10, 10, 0)),
                        ),
                )
            val result = controller.applyCurvePreset("古典交响", symphony)
            assertTrue(result is CommandResult.Ok)
            assertEquals(0x65, device.eq.selectedId)
            assertEquals(
                "我的音效 1",
                device.eq.customPresets
                    .single { it.id == 0x64 }
                    .name,
            )
            assertEquals(
                symphony,
                device.eq.customPresets
                    .single { it.id == 0x65 }
                    .gains,
            )
        }

    @Test
    fun `selecting a missing custom slot is rejected locally`() =
        test {
            assertEquals(CommandResult.Malformed, controller.selectCustomPreset(0x66))
        }

    @Test
    fun `tap writes use captured frames and readback`() =
        test {
            val double = controller.writeTapAction(TapKind.DOUBLE, EarSide.LEFT, Gestures6i.NEXT)
            assertTrue(double is CommandResult.Ok)
            assertEquals(Gestures6i.NEXT, device.doubleTap.left)
            assertTrue(device.rawRequests().contains("5A000600011F01010203C1"))

            val triple = controller.writeTapAction(TapKind.TRIPLE, EarSide.RIGHT, Gestures6i.PREVIOUS)
            assertTrue(triple is CommandResult.Ok)
            assertEquals(Gestures6i.PREVIOUS, device.tripleTap.right)
        }

    @Test
    fun `tap rejected write rolls back to previous action`() =
        test {
            device.rejectNextWriteOnce = true
            val result = controller.writeTapAction(TapKind.DOUBLE, EarSide.RIGHT, Gestures6i.NEXT)
            assertTrue(result is CommandResult.Rejected)
            assertEquals(Gestures6i.PLAY_PAUSE, device.doubleTap.right)
        }

    @Test
    fun `invalid tap action is rejected locally`() =
        test {
            assertEquals(
                CommandResult.Malformed,
                controller.writeTapAction(TapKind.DOUBLE, EarSide.LEFT, Gestures6i.PREVIOUS),
            )
            assertTrue(device.requests.isEmpty())
        }

    @Test
    fun `long press in call write uses captured frame and confirms`() =
        test {
            assertEquals(Gestures6i.NONE, device.longPress.inCall)
            val result = controller.writeLongPressAction(Gestures6i.LONG_PRESS_IN_CALL, Gestures6i.VOICE_ASSISTANT)
            assertTrue(result is CommandResult.Ok)
            assertEquals(Gestures6i.VOICE_ASSISTANT, device.longPress.inCall)
            assertTrue(device.rawRequests().contains("5A0006002B16040100751E"))
        }

    @Test
    fun `long press rejected write restores previous action`() =
        test {
            device.rejectNextWriteOnce = true
            val result = controller.writeLongPressAction(Gestures6i.LONG_PRESS_LEFT, Gestures6i.NONE)
            assertTrue(result is CommandResult.Rejected)
            assertEquals(Gestures6i.NOISE_CYCLE, device.longPress.left)
        }

    @Test
    fun `wear detection and dual connect writes confirm by readback`() =
        test {
            val wear = controller.setWearDetection(true)
            assertTrue(wear is CommandResult.Ok)
            assertEquals(true, device.wear)
            assertTrue(device.rawRequests().contains("5A0006002B10010101A956"))

            val dual = controller.setDualConnect(true)
            assertTrue(dual is CommandResult.Ok)
            assertEquals(true, device.dualConnect)
            assertTrue(device.rawRequests().contains("5A0006002B2E01010127E5"))
        }

    @Test
    fun `low latency is write only and keeps last acknowledged value`() =
        test {
            val on = controller.setLowLatency(true)
            assertTrue(on is CommandResult.Ok)
            assertEquals(true, controller.lowLatencyDesired)
            assertEquals(listOf(true), device.lowLatencyWrites.toList())
            assertTrue(device.rawRequests().contains("5A0006002B6C010101A411"))

            device.rejectNextWriteOnce = true
            val off = controller.setLowLatency(false)
            assertTrue(off is CommandResult.Rejected)
            assertEquals(true, controller.lowLatencyDesired)
            assertEquals(listOf(true), device.lowLatencyWrites.toList())
        }

    @Test
    fun `find ringing is confirmed through status polling`() =
        test {
            val ring = controller.setFindRinging(FindSide.LEFT, true)
            assertTrue(ring is CommandResult.Ok)
            assertEquals(FindStatus(FindSide.LEFT, ringing = true), (ring as CommandResult.Ok).value)
            assertEquals(true, device.ringing[FindSide.LEFT])
            assertTrue(device.requests.any { it.payload().toHex() == "2B5D01020000" })

            val stop = controller.setFindRinging(FindSide.LEFT, false)
            assertTrue(stop is CommandResult.Ok)
            assertEquals(false, device.ringing[FindSide.LEFT])
        }

    @Test
    fun `multipoint host list is collected from one packet per host`() =
        test {
            val result = controller.listMultipointHosts()
            assertTrue(result is CommandResult.Ok)
            val rows = (result as CommandResult.Ok).value
            assertEquals(listOf("11:22:33:44:55:66", "11:22:33:44:55:77"), rows.map { it.mac })
            assertEquals(listOf(0, 1), rows.map { it.index })
            assertTrue(rows[0].preferred)
            assertTrue(!rows[1].preferred)
            assertEquals("Phone", rows[0].name)
        }

    @Test
    fun `preferred host writes reversed mac and verifies by re-enumeration`() =
        test {
            val result = controller.setPreferredHost("11:22:33:44:55:77")
            assertTrue(result is CommandResult.Ok)
            assertTrue(device.hosts.first { it.mac == "11:22:33:44:55:77" }.preferred)
            assertTrue(device.requests.any { it.payload().toHex() == "2B320106775544332211" })
        }

    @Test
    fun `host connect action confirms and ignored action is reported`() =
        test {
            val result = controller.executeHostAction(HostAction.CONNECT, "11:22:33:44:55:77")
            assertTrue(result is CommandResult.Ok)
            assertTrue(device.hosts.first { it.mac == "11:22:33:44:55:77" }.connected)
            assertTrue(device.requests.any { it.payload().toHex() == "2B330106775544332211" })

            device.ignoreNextHostActionOnce = true
            val ignored = controller.executeHostAction(HostAction.DISCONNECT, "11:22:33:44:55:77")
            assertEquals(CommandResult.NoReply, ignored)
            assertTrue(device.hosts.first { it.mac == "11:22:33:44:55:77" }.connected)
        }

    @Test
    fun `invalid mac and unknown host are rejected`() =
        test {
            assertEquals(CommandResult.Malformed, controller.setPreferredHost("not-a-mac"))
            assertTrue(device.requests.isEmpty())
            assertEquals(
                CommandResult.Malformed,
                controller.executeHostAction(HostAction.DISCONNECT, "AA:BB:CC:DD:EE:01"),
            )
        }
}
