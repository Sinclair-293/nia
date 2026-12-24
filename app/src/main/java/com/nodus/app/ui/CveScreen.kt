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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nodus.app.ChatViewModel
import com.nodus.app.Screen
import com.nodus.app.net.Osv
import com.nodus.app.net.OsvEcosystem
import com.nodus.app.net.OsvFinding
import com.nodus.app.tr

/** pip·npm 등 패키지의 알려진 취약점을 폰이 osv.dev에 직접 조회한다. 레드팀 관점에서 본인 시스템의 약점을 찾는 용도다. */
@Composable
fun CveScreen(vm: ChatViewModel) {
    val cve = vm.cve
    val close = { vm.screen = Screen.SETTINGS }
    BackHandler(onBack = close)
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(close) { Icon(Glyphs.ArrowBack, tr("뒤로", "Back")) }
                Text(tr("CVE 조회 (OSV)", "CVE lookup (OSV)"), Modifier.weight(1f).padding(start = 4.dp), style = MaterialTheme.typography.titleLarge)
            }
            Column(
                Modifier.widthIn(max = 720.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp).padding(top = 4.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Hint(tr(
                    "폰이 osv.dev에 직접 조회합니다. 패키지 목록은 AI 제공사로 가지 않고, 각 항목의 'AI에게 물어보기'를 눌러 보낼 때만 그 항목이 AI로 갑니다.",
                    "Your phone queries osv.dev directly. The package list does not go to the AI provider — only the item you tap 'Ask the AI' on is sent.",
                ))
                Text(tr("생태계", "Ecosystem"), fontSize = 13.sp, fontWeight = FontWeight.Medium)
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
                    if (cve.input.isNotBlank() || cve.findings != null) {
                        SoftButton(cve::clear, enabled = !cve.scanning) { Text(tr("지우기", "Clear")) }
                    }
                }
                cve.error?.let { ErrorText(it) }
                cve.findings?.let { Results(it, cve.scannedCount, cve.cappedInput) { question -> vm.askInChat(question) } }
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
private fun Results(findings: List<OsvFinding>, scanned: Int, capped: Boolean, onAsk: (String) -> Unit) =
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (capped) Hint(tr("목록이 길어 앞 ${Osv.MAX}개만 조회했습니다.", "The list was long, so only the first ${Osv.MAX} were scanned."))
        if (findings.isEmpty()) {
            Meta(tr("조회한 ${scanned}개 패키지에서 알려진 취약점을 찾지 못했습니다.", "No known vulnerabilities in the $scanned package(s) scanned."), strong = true)
            Hint(tr("버전이 정확하지 않으면 못 찾을 수 있습니다.", "Results can miss if the versions are not exact."))
        } else {
            Meta(tr("${scanned}개 중 ${findings.size}개 패키지에서 취약점을 찾았습니다.", "Found vulnerabilities in ${findings.size} of $scanned package(s)."), strong = true)
            findings.forEach { f ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("${f.pkg.name} ${f.pkg.version}", fontFamily = JetBrainsMono, fontSize = 13.sp, color = Palette.Error, fontWeight = FontWeight.Medium)
                    f.vulns.forEach { v ->
                        val tag = v.cve ?: v.id
                        Text("• $tag" + if (v.summary.isNotBlank()) " — ${v.summary}" else "", fontSize = 12.sp, lineHeight = 17.sp, color = Palette.Muted)
                    }
                    SoftButton({ onAsk(cveQuestion(f)) }) { Text(tr("AI에게 물어보기", "Ask the AI")) }
                }
            }
        }
    }

/** 방어(레드팀) 관점의 질문. 보낼 때 비로소 AI 제공사로 가므로 본인 시스템의 약점을 고치려는 뜻을 분명히 적는다. */
private fun cveQuestion(f: OsvFinding): String {
    val list = f.vulns.joinToString("\n") { "- ${it.cve ?: it.id}" + if (it.summary.isNotBlank()) ": ${it.summary}" else "" }
    return tr(
        "제가 소유한 시스템에서 쓰는 ${f.pkg.name} ${f.pkg.version}(${f.pkg.ecosystem})에 다음 취약점이 있습니다. 각각이 실제로 어떤 위험인지, 어느 버전으로 올리거나 어떻게 완화하면 되는지 방어 관점에서 알려 주세요.\n\n$list",
        "The ${f.pkg.name} ${f.pkg.version} (${f.pkg.ecosystem}) package on my own system has the vulnerabilities below. From a defensive viewpoint, explain the real risk of each and which version to upgrade to or how to mitigate.\n\n$list",
    )
}
