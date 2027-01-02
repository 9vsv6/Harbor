package app.harbor.android.ui

import androidx.compose.runtime.Composable
import app.harbor.android.data.Repository
import app.harbor.android.perf.Perf

/** The first launch's questions: PC's setup window on phones and tablets, Big Picture's page on a TV. */
@Composable
internal fun FirstLaunchSetup(repository: Repository, step: Int) {
    if (Perf.isTv) app.harbor.android.ui.tv.TvSetup(repository, step) else PhoneFirstLaunchSetup(repository, step)
}
