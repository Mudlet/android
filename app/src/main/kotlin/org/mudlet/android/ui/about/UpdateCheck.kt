package org.mudlet.android.ui.about

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.mudlet.android.R
import org.mudlet.android.update.PtbUpdateCheck
import org.mudlet.android.update.PtbUpdates

const val PLAY_LISTING = "https://play.google.com/store/apps/details?id="
const val APP_RELEASES = "$APP_REPOSITORY/releases"

/**
 * Where this copy's updates come from (docs/ptb.md, "A newer build from GitHub"). A test build from GitHub has "Check
 * for updates", which asks GitHub at once and says whether it is the newest, with Download when it is not. A copy Google
 * Play installed says Play updates it and opens its page there. Any other, such as the stable app from GitHub, opens the
 * releases.
 */
@Composable
internal fun UpdateCheck(open: (String) -> Unit) {
    when {
        PtbUpdates.installedByPlay -> {
            Paragraph(stringResource(R.string.about_updates_play))
            val app = LocalContext.current.packageName
            LinkButton(stringResource(R.string.about_updates_open_play)) { open(PLAY_LISTING + app) }
        }

        PtbUpdates.applies -> {
            TextButton(PtbUpdates::checkNow, Modifier.padding(horizontal = 4.dp), enabled = !PtbUpdates.checkingNow) {
                Text(stringResource(R.string.about_updates_check))
            }
            val answer = PtbUpdates.checkedNow
            val found = when {
                PtbUpdates.checkingNow -> R.string.about_updates_checking
                answer == PtbUpdateCheck.Answer.Newest -> R.string.about_updates_newest
                answer is PtbUpdateCheck.Answer.Newer -> R.string.ptb_notice_text
                answer == PtbUpdateCheck.Answer.Failed -> R.string.about_updates_failed
                else -> null
            }
            if (found != null) {
                // Read out as it appears: GitHub answers after the button was pressed
                Text(
                    stringResource(found),
                    Modifier.padding(horizontal = 16.dp, vertical = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (answer is PtbUpdateCheck.Answer.Newer) {
                val download = stringResource(R.string.ptb_notice_download_description)
                TextButton({ open(PtbUpdateCheck.RELEASE_PAGE) }, Modifier.padding(horizontal = 4.dp).semantics { contentDescription = download }) {
                    Text(stringResource(R.string.ptb_notice_download))
                }
            }
        }

        else -> {
            Paragraph(stringResource(R.string.about_updates_releases))
            LinkButton(stringResource(R.string.about_updates_open_releases)) { open(APP_RELEASES) }
        }
    }
}
