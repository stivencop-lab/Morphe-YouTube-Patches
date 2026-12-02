package app.morphe.patches.youtube.sponsorblock

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.booleanOption
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.stringOption
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val SB_CONTROLLER = "Lapp/revanced/integrations/youtube/sponsorblock/SegmentPlaybackController;"

internal object SeekbarFingerprint : Fingerprint(
    definingClass = "Ljzf;",
    filters = listOf(
        app.morphe.patcher.string("timed_markers_width"),
    ),
)

internal object PlayerControllerSetTimeFingerprint : Fingerprint(
    definingClass = "Latjj;",
    filters = listOf(
        app.morphe.patcher.string("Media progress reported outside media playback: %s"),
    ),
)

@Suppress("unused")
val sponsorBlockPatch = patch(
    name = "SponsorBlock",
    description = "Skips sponsored segments and self-promotion using the SponsorBlock database.",
    default = true,
) {
    category("Ads")
    compatibleWith(*AppCompatibilities.youtube())

    booleanOption(
        key = "sbEnabled",
        title = "Enable SponsorBlock",
        description = "Automatically skip sponsor segments in videos.",
        default = true,
    )
    stringOption(
        key = "sbApiUrl",
        title = "SponsorBlock API URL",
        description = "Server used to fetch segment data.",
        default = "https://sponsor.ajay.app",
        required = false,
    )

    extendWith("sponsorblock.dex")

    execute {
        val seekbarClass = SeekbarFingerprint.match().classDef
        val onDraw = seekbarClass.methods.single { it.name == "onDraw" }
        val instructions = onDraw.instructions.toList()

        val drawCircleIndex = instructions.indexOfFirst {
            val ref = (it as? ReferenceInstruction)?.reference as? MethodReference
            ref?.name == "drawCircle"
        }
        if (drawCircleIndex == -1) throw PatchException("drawCircle not found in seekbar onDraw")
        val drawInstruction = instructions[drawCircleIndex] as FiveRegisterInstruction
        onDraw.addInstruction(
            drawCircleIndex,
            "invoke-static {v${drawInstruction.registerC}, v${drawInstruction.registerE}}, " +
                "$SB_CONTROLLER->drawSponsorTimeBars(Landroid/graphics/Canvas;F)V",
        )

        val roundIndex = instructions.indexOfFirst {
            val ref = (it as? ReferenceInstruction)?.reference as? MethodReference
            ref?.definingClass == "Ljava/lang/Math;" && ref?.name == "round"
        }
        if (roundIndex != -1) {
            val roundOp = instructions[roundIndex]
            val roundReg: Int = when (roundOp) {
                is OneRegisterInstruction -> roundOp.registerA
                is FiveRegisterInstruction -> roundOp.registerD
                else -> throw PatchException("Unexpected Math.round instruction format")
            }
            onDraw.addInstruction(
                roundIndex + 1,
                "invoke-static {v$roundReg}, $SB_CONTROLLER->setSponsorBarThickness(I)V",
            )
        }

        val timeMethod = PlayerControllerSetTimeFingerprint.match().method
        timeMethod.addInstructions(
            0,
            "invoke-static/range {p2 .. p3}, $SB_CONTROLLER->setVideoTime(J)V",
        )
    }
}
