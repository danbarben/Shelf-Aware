package com.continuara.app.ui

import com.continuara.app.R
import com.continuara.app.t
import com.continuara.app.tn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.continuara.app.data.Reading
import com.continuara.app.data.Related

/** Responde a «¿puedo leer esto ya?» según lo que has leído. */
@Composable
fun ContextBefore(reading: Reading, neighbours: Boolean = false) {
    val read = LocalServices.current.user.read
    fun Related.done() = done(read)
    val must = reading.before.filter { it.must }
    val left = must.filter { !it.done() }
    Column(Modifier.fillMaxWidth()) {
        Heading(t(R.string.before_q))
        Text(
            when {
                left.isNotEmpty() -> t(R.string.before_yes, names(left.map { it.title }))
                must.isNotEmpty() -> t(R.string.before_done)
                reading.before.any { !it.done() } -> t(R.string.before_helps)
                reading.before.isNotEmpty() -> t(R.string.before_known)
                reading.previous != null -> t(R.string.before_series)
                else -> t(R.string.before_none)
            },
            Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp), style = MaterialTheme.typography.bodyLarge,
        )
        reading.before.forEach { RelatedRow(it, it.done(), if (it.must) t(R.string.needed) else t(R.string.recommended)) }
        if (neighbours) reading.previous?.let { Direction(t(R.string.just_before), it) }
    }
}

private fun Related.done(read: Map<String, Unit>) = issues.isNotEmpty() && issues.all { read.containsKey(it.id) }

/** Por dónde sigue la historia. */
@Composable
fun ContextAfter(reading: Reading, neighbours: Boolean = false) {
    val read = LocalServices.current.user.read
    if (reading.after.isEmpty() && (!neighbours || reading.following == null)) return
    Column(Modifier.fillMaxWidth()) {
        Heading(t(R.string.next_up))
        if (neighbours) reading.following?.let { Direction(t(R.string.just_after), it) }
        reading.after.forEach { RelatedRow(it, it.done(read), null) }
    }
}

private fun names(all: List<String>) = if (all.size < 2) all.joinToString() else all.dropLast(1).joinToString(", ") + " " + t(R.string.and) + " " + all.last()

@Composable
private fun RelatedRow(r: Related, done: Boolean, tag: String?) {
    val nav = LocalNav.current
    val read = LocalServices.current.user.read
    val ink = LocalInks.current
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.fillMaxWidth().clickable { if (r.event != null) nav.event(r.event.id) else nav.issue(r.issue!!.id) }.padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(r.issue ?: r.main.firstOrNull(), 64.dp, label = r.title)
        Column(Modifier.weight(1f).padding(start = 16.dp)) {
            if (tag != null) Tag(tag, if (r.must) ink.main else ink.tie)
            Text(r.title, style = MaterialTheme.typography.titleLarge)
            Text(r.why, style = MaterialTheme.typography.bodyMedium)
            val n = r.issues.count { read.containsKey(it.id) }
            Text(
                when {
                    done -> t(R.string.read)
                    r.event == null -> t(R.string.starts_here)
                    n > 0 -> t(R.string.n_essentials_read, n, r.issues.size)
                    else -> tn(R.plurals.essentials, r.issues.size)
                },
                style = MaterialTheme.typography.bodyMedium, color = quiet,
            )
        }
    }
}
