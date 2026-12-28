package com.nodus.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import com.nodus.app.ChatViewModel
import com.nodus.app.Screen
import com.nodus.app.net.OsvEcosystem
import com.nodus.app.net.OsvFinding
import com.nodus.app.net.OsvVuln
import com.nodus.app.plural
import com.nodus.app.tr

/** pip·npm 등 패키지의 알려진 취약점을 폰이 osv.dev에 직접 조회한다. 레드팀 관점에서 본인 시스템의 약점을 찾는 용도다. */
@Composable
fun CveScreen(vm: ChatViewModel) {
    val cve = vm.cve
    val close = { vm.screen = Screen.SETTINGS }
    BackHandler(onBack = close)
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().padding(Space.s), verticalAlignment = Alignment.CenterVertically) {
                IconButton(close) { Icon(Glyphs.ArrowBack, tr("뒤로", "Back")) }
                Text(tr("CVE 조회 (OSV)", "CVE lookup (OSV)"), Modifier.weight(1f).padding(start = Space.s), style = MaterialTheme.typography.titleLarge)
            }
            Column(
                Modifier.widthIn(max = Width.reading).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = Space.l).padding(top = Space.s, bottom = Space.xxl),
                verticalArrangement = Arrangement.spacedBy(Space.l),
            ) {
                Hint(tr(
                    "폰이 osv.dev에 직접 조회합니다. 패키지 목록은 AI 제공사로 가지 않고, 각 항목의 'AI에게 물어보기'를 눌러 보낼 때만 그 항목이 AI로 갑니다.",
                    "Your phone queries osv.dev directly. The package list does not go to the AI provider — only the item you tap 'Ask the AI' on is sent.",
                ))
                Text(tr("생태계", "Ecosystem"), fontSize = TextSize.body, fontWeight = FontWeight.Medium)
                Choices {
                    OsvEcosystem.entries.forEach { e -> Choice(cve.ecosystem == e, { cve.ecosystem = e }, e.display()) }
                }
                Field(
                    value = cve.input,
                    onValueChange = { cve.input = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(tr("패키지 목록", "Package list")) },
                    placeholder = { Text(ecoHint(cve.ecosystem)) },
                    minLines = 4,
                )
                Hint(ecoHint(cve.ecosystem))
                Choices {
                    SoftButton(cve::scan, enabled = !cve.scanning && cve.input.isNotBlank()) {
                        Text(if (cve.scanning) tr("조회 중…", "Scanning…") else tr("조회", "Scan"))
                    }
                    if (cve.scanning) SoftButton(cve::stop) { Text(tr("중단", "Stop")) }
                    else if (cve.input.isNotBlank() || cve.findings != null) SoftButton(cve::clear) { Text(tr("지우기", "Clear")) }
                }
                cve.error?.let { ErrorText(it) }
                if (cve.unread.isNotEmpty()) Hint(tr(
                    "읽지 못해 조회하지 않은 ${cve.unread.size}줄: ${cve.unread.take(5).joinToString(" / ")}${if (cve.unread.size > 5) " …" else ""}\n범위(^1.2, >=1.0)가 아니라 설치된 버전을 적어야 합니다.",
                    "${plural(cve.unread.size, "line")} could not be read and were not scanned: ${cve.unread.take(5).joinToString(" / ")}${if (cve.unread.size > 5) " …" else ""}\nUse the installed version, not a range (^1.2, >=1.0).",
                ))
                cve.findings?.let { Results(it, cve.scannedCount) { question -> vm.askInChat(question) } }
            }
        }
    }
}

private fun ecoHint(e: OsvEcosystem): String = when (e) {
    OsvEcosystem.PYPI -> tr("pip freeze 결과를 붙여 넣으세요. 한 줄에 하나: jinja2==3.1.2", "Paste pip freeze output. One per line: jinja2==3.1.2")
    OsvEcosystem.NPM -> tr("한 줄에 하나: lodash@4.17.21", "One per line: lodash@4.17.21")
    OsvEcosystem.MAVEN -> tr("한 줄에 하나: group:artifact:version", "One per line: group:artifact:version")
    else -> tr("한 줄에 하나: 이름과 버전 (예: name==1.2.3 또는 name 1.2.3)", "One per line: name and version (e.g. name==1.2.3 or name 1.2.3)")
}

@Composable
private fun Results(findings: List<OsvFinding>, scanned: Int, onAsk: (String) -> Unit) =
    Column(verticalArrangement = Arrangement.spacedBy(Space.l)) {
        if (findings.isEmpty()) {
            Meta(tr("조회한 ${scanned}개 패키지에서 알려진 취약점을 찾지 못했습니다.", "No known vulnerabilities in the $scanned package(s) scanned."), strong = true)
            Hint(tr("버전이 정확하지 않으면 못 찾을 수 있습니다.", "Results can miss if the versions are not exact."))
        } else {
            Meta(tr("${scanned}개 중 ${findings.size}개 패키지에서 취약점을 찾았습니다.", "Found vulnerabilities in ${findings.size} of $scanned package(s)."), strong = true)
            findings.forEach { f ->
                var all by remember(f) { mutableStateOf(false) }
                val shown = if (all) f.vulns else f.vulns.take(SHOWN)
                Column(verticalArrangement = Arrangement.spacedBy(Space.s)) {
                    Text("${f.pkg.name} ${f.pkg.version}", fontFamily = JetBrainsMono, fontSize = TextSize.body, color = Palette.Error, fontWeight = FontWeight.Medium)
                    shown.forEach { v ->
                        val tag = v.cve ?: v.id
                        Text("• $tag" + if (v.summary.isNotBlank()) " — ${v.summary}" else "", fontSize = TextSize.small, lineHeight = TextSize.small.reading, color = Palette.Muted)
                    }
                    if (shown.size < f.vulns.size) TextAction(tr("${f.vulns.size - shown.size}개 더 보기", "Show ${f.vulns.size - shown.size} more")) { all = true }
                    SoftButton({ onAsk(cveQuestion(f, shown)) }) { Text(tr("AI에게 물어보기", "Ask the AI")) }
                }
            }
        }
    }

/** 패키지마다 처음에 보여 줄 취약점 수. 나머지는 눌러서 펼친다. */
private const val SHOWN = 30

/** 방어(레드팀) 관점의 질문. 화면에 펼친 취약점만 담는다. 보낼 때 비로소 AI 제공사로 가므로 본인 시스템의 약점을 고치려는 뜻을 분명히 적는다. */
private fun cveQuestion(f: OsvFinding, shown: List<OsvVuln>): String {
    val rest = f.vulns.size - shown.size
    val list = shown.joinToString("\n") { "- ${it.cve ?: it.id}" + if (it.summary.isNotBlank()) ": ${it.summary}" else "" } +
        if (rest > 0) tr("\n- 이 밖에 ${rest}개", "\n- and $rest more") else ""
    return tr(
        "제가 소유한 시스템에서 쓰는 ${f.pkg.name} ${f.pkg.version}(${f.pkg.ecosystem})에 다음 취약점이 있습니다. 각각이 실제로 어떤 위험인지, 어느 버전으로 올리거나 어떻게 완화하면 되는지 방어 관점에서 알려 주세요.\n\n$list",
        "The ${f.pkg.name} ${f.pkg.version} (${f.pkg.ecosystem}) package on my own system has the vulnerabilities below. From a defensive viewpoint, explain the real risk of each and which version to upgrade to or how to mitigate.\n\n$list",
    )
}
