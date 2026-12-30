package eu.siacs.conversations.ui.fragment.settings

import am.cyberhayq.chat.lock.AppLock
import am.cyberhayq.chat.lock.CodeEntry
import am.cyberhayq.chat.lock.FingerprintKey
import am.cyberhayq.chat.lock.LockFile
import am.cyberhayq.chat.lock.LockScreen
import am.cyberhayq.chat.ui.common.confirmAction
import am.cyberhayq.chat.ui.settings.SettingsContent
import am.cyberhayq.chat.ui.settings.SettingsSummaryLineHeight
import am.cyberhayq.chat.ui.settings.settingsPage
import am.cyberhayq.chat.ui.settings.settingsPageAnimator
import android.animation.Animator
import android.hardware.biometrics.BiometricManager
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import eu.siacs.conversations.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Sets, changes and turns off the PIN. With a PIN it asks for it first, each time the page is opened or the app was left. */
class LockSettingsFragment : Fragment() {

    private sealed interface Step {
        data object Current : Step
        data object Menu : Step
        data object Choose : Step
        /** The new code, and once more when [first] is there. */
        data class New(val kind: String, val first: String? = null, @param:StringRes val message: Int? = null) : Step
    }

    private var visit by mutableIntStateOf(0)
    private var question: AlertDialog? = null

    override fun onStop() {
        super.onStop()
        visit++
        question?.dismiss()
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        settingsPage(this, ComposeView(requireContext()).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent { SettingsContent { key(visit) { Page() } } }
        })

    @Composable
    private fun Page() {
        var step by remember { mutableStateOf<Step>(if (AppLock.kind == null) Step.Choose else Step.Current) }
        when (val now = step) {
            Step.Current -> LockScreen { step = Step.Menu }
            Step.Menu -> Rows {
                PageRow(R.string.tatrak_lock_change, R.string.tatrak_lock_on) { step = Step.Choose }
                FingerprintRow()
                if (AppLock.kind != "own") ShuffleRow()
                PageRow(R.string.tatrak_lock_turn_off) { askTurnOff { step = Step.Choose } }
            }
            Step.Choose -> Rows {
                PageRow(R.string.tatrak_lock_digits6) { step = Step.New("digits6") }
                PageRow(R.string.tatrak_lock_digits4) { step = Step.New("digits4") }
                PageRow(R.string.tatrak_lock_own, R.string.tatrak_lock_own_summary) { step = Step.New("own") }
            }
            is Step.New -> key(now) { NewCode(now) { step = it } }
        }
    }

    @Composable
    private fun NewCode(step: Step.New, go: (Step) -> Unit) {
        var message by remember { mutableStateOf(step.message) }
        val title = when {
            step.first != null -> R.string.tatrak_lock_repeat
            step.kind == "own" -> R.string.tatrak_lock_new_own
            else -> R.string.tatrak_lock_new_pin
        }
        CodeEntry(step.kind, stringResource(title), message?.let { stringResource(it) }) { code ->
            when {
                !LockFile.fits(step.kind, code) -> false.also { message = R.string.tatrak_lock_own_summary }
                step.first == null -> true.also { go(Step.New(step.kind, first = code)) }
                step.first != code -> false.also { go(Step.New(step.kind, message = R.string.tatrak_lock_mismatch)) }
                withContext(Dispatchers.IO) { AppLock.setCode(step.kind, code) } -> true.also { go(Step.Menu) }
                else -> false.also { message = R.string.tatrak_lock_not_saved }
            }
        }
    }

    @Composable
    private fun FingerprintRow() {
        val context = LocalContext.current
        if (remember { FingerprintKey.sensor(context) } == BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE) return
        var on by remember { mutableStateOf(AppLock.fingerprint == "on") }
        val title = FingerprintKey.text(context, R.string.tatrak_lock_fingerprint, R.string.tatrak_lock_fingerprint_or_face)
        SwitchRow(title, on) { turnOn ->
            if (turnOn) askFingerprintOn { on = it }
            else lifecycleScope.launch {
                on = false
                on = !withContext(Dispatchers.IO) { AppLock.turnFingerprintOff() }
            }
        }
    }

    @Composable
    private fun ShuffleRow() {
        var on by remember { mutableStateOf(AppLock.shuffleDigits) }
        SwitchRow(R.string.tatrak_lock_shuffle, on) { turnOn ->
            on = turnOn
            lifecycleScope.launch {
                val saved = withContext(Dispatchers.IO) { AppLock.setShuffleDigits(turnOn) }
                on = AppLock.shuffleDigits
                if (!saved) context?.let { Toast.makeText(it, R.string.tatrak_lock_not_saved, Toast.LENGTH_LONG).show() }
            }
        }
    }

    @Composable
    private fun SwitchRow(@StringRes title: Int, on: Boolean, onChange: (Boolean) -> Unit) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange).padding(horizontal = 20.dp, vertical = 12.dp),
        ) {
            Text(stringResource(title), fontSize = 16.sp, modifier = Modifier.weight(1f))
            Switch(checked = on, onCheckedChange = null)
        }
    }

    private fun askFingerprintOn(done: (Boolean) -> Unit) {
        val context = requireContext()
        fun text(fingerprint: Int, orFace: Int) = getString(FingerprintKey.text(context, fingerprint, orFace))
        if (FingerprintKey.sensor(context) == BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED) {
            Toast.makeText(context, text(R.string.tatrak_lock_fingerprint_none, R.string.tatrak_lock_fingerprint_or_face_none), Toast.LENGTH_LONG).show()
            return
        }
        question = confirmAction(
            context,
            text(R.string.tatrak_lock_fingerprint, R.string.tatrak_lock_fingerprint_or_face),
            text(R.string.tatrak_lock_fingerprint_warning, R.string.tatrak_lock_fingerprint_or_face_warning),
            R.string.enable,
        ) {
            lifecycleScope.launch {
                val turnedOn = withContext(Dispatchers.IO) { AppLock.turnFingerprintOn() }
                done(turnedOn)
                if (!turnedOn) getContext()?.let { Toast.makeText(it, R.string.tatrak_lock_fingerprint_failed, Toast.LENGTH_LONG).show() }
            }
        }
    }

    private fun askTurnOff(done: () -> Unit) {
        question = confirmAction(requireContext(), getString(R.string.tatrak_lock_turn_off), getString(R.string.tatrak_lock_turn_off_question), R.string.disable) {
            lifecycleScope.launch {
                if (withContext(Dispatchers.IO) { AppLock.turnOff() }) done()
                else context?.let { Toast.makeText(it, R.string.tatrak_lock_not_saved, Toast.LENGTH_LONG).show() }
            }
        }
    }

    @Composable
    private fun Rows(content: @Composable () -> Unit) {
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
            Column(Modifier.verticalScroll(rememberScrollState())) { content() }
        }
    }

    @Composable
    private fun PageRow(@StringRes title: Int, @StringRes summary: Int? = null, onClick: () -> Unit) {
        Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 12.dp)) {
            Text(stringResource(title), fontSize = 16.sp)
            if (summary != null) {
                Text(
                    stringResource(summary), fontSize = 13.sp, lineHeight = SettingsSummaryLineHeight,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    override fun onCreateAnimator(transit: Int, enter: Boolean, nextAnim: Int): Animator? = settingsPageAnimator(this, enter)

    override fun onStart() {
        super.onStart()
        requireActivity().setTitle(R.string.tatrak_lock_title)
    }
}
