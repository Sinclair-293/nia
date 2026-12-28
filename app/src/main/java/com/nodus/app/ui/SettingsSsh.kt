package com.nodus.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.nodus.app.ChatViewModel
import com.nodus.app.Screen
import com.nodus.app.data.SshServer
import com.nodus.app.data.WhitelistMode
import com.nodus.app.logic.Evidence
import com.nodus.app.logic.ServerSetup
import com.nodus.app.logic.Ssh
import com.nodus.app.logic.Tailnet
import com.nodus.app.tr
import java.util.Base64

/** SSH가 다루는 정보. 동작이 바뀌면 함께 고친다. */
private val processing get() = listOf(
    tr("처리하는 정보", "What is processed") to tr(
        "서버 주소, 포트, 아이디, 비밀번호, 서버의 호스트 키, 앱이 만든 SSH 키, 실행한 명령과 그 출력",
        "Server address, port, username, password, the server's host key, the SSH key made by the app, and the commands you run and their output",
    ),
    tr("쓰는 목적", "Why") to tr(
        "본인 서버에 접속해 허락한 명령('명령 자동 실행'을 켰으면 AI가 낸 명령)을 실행하고, 원하면 결과를 AI에게 묻는 데만 씁니다.",
        "Only to connect to your own server, run the commands you approve (or those the AI proposes, if you turn on 'Run commands automatically'), and ask the AI about the results if you want to.",
    ),
    tr("기기에 저장하는 것", "Stored on this device") to tr(
        "서버 주소, 포트, 아이디, 호스트 키는 암호화해 저장합니다. SSH 개인키는 Android Keystore 안에 만들어 앱도 꺼낼 수 없습니다. ",
        "The server address, port, username, and host key are stored encrypted. The SSH private key is created inside the Android Keystore, and even the app cannot extract it. ",
    ) + tr(
        "명령과 출력은 다른 대화처럼 앱 전용 공간에 저장되며 따로 암호화하지 않습니다. 내보낸 백업 파일에도 들어갑니다. ",
        "Commands and output are stored in the app's private storage like your other chats, without separate encryption, and are included in exported backups. ",
    ) + tr(
        "실행 기록에는 시각, 서버, 명령, 종료 코드만 따로 남깁니다. 출력은 넣지 않고, 명령 속의 비밀 값은 찾은 것만 가립니다. 백업 파일에는 들어가지 않습니다. 임시 대화에서 실행한 명령은 기록하지 않습니다.",
        "The command log separately keeps only the time, server, command, and exit code. It never includes output, and secrets found in commands are masked. It is not part of backups. Commands run in temporary chats are not logged.",
    ),
    tr("저장하지 않는 것", "Not stored") to tr(
        "서버 비밀번호는 저장하지 않습니다. SSH 키를 등록할 때 한 번 쓰고 버립니다. 지문과 PIN은 시스템만 확인하고 앱에는 통과했는지만 알려 줍니다.",
        "The server password is not stored. It is used once to register the SSH key and is then discarded. Your fingerprint and PIN are checked by the system, which only tells the app whether you passed.",
    ),
    tr("서버에 남기는 것", "Left on your server") to tr(
        "~/.ssh/authorized_keys에 공개키 한 줄을 넣고 ~/${Ssh.FOLDER} 폴더를 만듭니다. 접속 기록은 서버의 로그에 남습니다.",
        "One public key line in ~/.ssh/authorized_keys and a ~/${Ssh.FOLDER} folder. Connections are recorded in the server's logs.",
    ),
    tr("보내는 곳", "Where it is sent") to tr(
        "명령은 본인 서버로 암호화해 보냅니다. 출력은 'AI에게 보내기'가 든 버튼을 눌렀을 때와 '명령 자동 실행'을 켰을 때만 OpenRouter와 모델 제공사(직접 연결한 모델은 그 회사, 등록한 AI 서버의 모델은 그 서버)에 보내며, 그 대화에서 이어 묻는 동안 다시 전송됩니다. ",
        "Commands go to your own server over an encrypted connection. Output is sent to OpenRouter and the model provider (or directly to the company of a directly connected model, or to your registered AI server for its models) only when you tap a button that sends it to the AI or when 'Run commands automatically' is on, and is sent again while you continue that chat. ",
    ) + tr(
        "서버 주소, 아이디, 비밀번호, SSH 키는 AI에게 보내지 않습니다. 다만 출력에 주소나 아이디가 들어 있으면 함께 전달됩니다. 개발자에게는 아무것도 보내지 않습니다.",
        "The server address, username, password, and SSH key are not sent to the AI, but if the output contains the address or username, it is included. Nothing is sent to the developer.",
    ),
    tr("보관 기간과 삭제", "Retention and deletion") to tr(
        "'서버 삭제'를 누르면 기기의 서버 정보와 SSH 키, 서버의 공개키를 지웁니다. 명령과 출력은 대화를 삭제할 때, 실행 기록은 '모두 지우기'를 누를 때 지워집니다. AI에게 보낸 내용의 보관 기간은 각 회사의 정책을 따릅니다.",
        "'Delete server' erases the server details and SSH key on this device and the public key on the server. Commands and output are erased when you delete the chat, and the command log when you tap 'Delete all'. Content sent to the AI is retained under each company's policy.",
    ),
)

/** 빨간 글씨로 보여 주는 위험 */
private fun risks(never: Boolean, auto: Boolean) = listOfNotNull(
    tr(
        "지금은 '명령 자동 실행'이 켜져 있어, AI가 낸 명령이 위험한 것까지 허락 없이 실행됩니다. 병렬 작업의 AI들도 각자 명령을 실행합니다.",
        "'Run commands automatically' is on, so every command from the AI, dangerous ones included, runs without your approval. The AIs in parallel work run their own commands too.",
    ).takeIf { auto },
    tr(
        "허락한 명령은 서버에서 실제로 실행되며 되돌릴 수 없습니다. 파일이 지워지거나 서버가 망가질 수 있습니다.",
        "Commands you approve really run on your server and cannot be undone. They can delete files or break the server.",
    ),
    tr(
        "~/${Ssh.FOLDER} 폴더는 시작 위치일 뿐 울타리가 아닙니다. 명령은 이 계정이 볼 수 있는 모든 파일에 닿을 수 있습니다. root 대신 권한이 적은 전용 계정을 쓰세요.",
        "The ~/${Ssh.FOLDER} folder is only the starting point, not a fence. Commands can reach every file this account can. Use a dedicated account with few permissions instead of root.",
    ),
    tr(
        "AI는 틀린 명령이나 위험한 명령을 낼 수 있습니다. 파일이나 출력에 숨은 글이 AI를 속일 수도 있습니다. 뜻을 모르는 명령은 허락하지 마세요.",
        "The AI can propose wrong or dangerous commands, and text hidden in files or output can trick it. Do not approve a command you do not understand.",
    ),
    tr(
        "출력이나 메모리 내용에 비밀번호, 키, 개인정보가 있으면 AI 회사에 전달되며 되돌릴 수 없습니다.",
        "If output or memory contents contain passwords, keys, or personal data, they reach the AI company and cannot be taken back.",
    ),
    tr(
        "출처를 모르는 바이너리를 디버깅하면 그 프로그램이 서버에서 실제로 실행됩니다. 중요한 자료가 없는 가상 머신에서 하세요.",
        "Debugging a binary from an unknown source really runs it on your server. Do it in a virtual machine without important data.",
    ),
    tr(
        "기기를 잃어버리면 서버의 ~/.ssh/authorized_keys에서 nodus로 끝나는 줄을 지우세요. ",
        "If you lose this device, delete the line ending in nodus from ~/.ssh/authorized_keys on the server. ",
    ) + if (never) tr(
        "지금은 'SSH 잠그지 않음'이 켜져 있어, 잠금 풀린 기기를 든 사람은 누구나 서버에서 명령을 실행할 수 있습니다.",
        "'Never lock SSH' is on, so anyone holding this device while it is unlocked can run commands on the server.",
    ) else tr(
        "접속할 때 지문이나 기기 잠금(PIN·패턴·비밀번호)을 확인하지만, 인증한 뒤 다시 잠기기 전까지는 이 기기를 든 사람이 명령을 실행할 수 있습니다. 기기의 PIN을 아는 사람도 접속할 수 있습니다.",
        "Connecting requires your fingerprint or device lock (PIN, pattern, or password), but after you verify, anyone holding the device can run commands until it locks again. Anyone who knows the device PIN can connect too.",
    ),
    tr(
        "본인 서버나 허락받은 서버에만 쓰세요. 남의 서버에 허락 없이 접속하면 처벌받을 수 있습니다.",
        "Use it only on servers you own or have permission to use. Unauthorized access can be a crime.",
    ),
)

@Composable
fun SshSection(vm: ChatViewModel) {
    val on = vm.settings.sshEnabled
    var reading by remember { mutableStateOf(false) }
    val never = vm.lock.rules.sshNever
    DisposableEffect(vm) { onDispose(vm.ssh::clear) }
    Section(tr("SSH 원격 디버깅", "SSH remote debugging")) {
        Toggle(tr("SSH 사용", "Use SSH"), tr(
            "본인 리눅스 서버에서 AI가 낸 명령을 허락하면 하나씩 실행",
            "Runs commands proposed by the AI on your own Linux server, one at a time, when you approve them",
        ), on) { if (it) reading = true else vm.setSshEnabled(false) }
        if (on) {
            if (never) ErrorText(tr(
                "잠금 꺼짐 · 잠금 풀린 이 기기를 든 사람은 누구나 서버에서 명령을 실행할 수 있습니다.",
                "Lock is off · anyone holding this device while it is unlocked can run commands on your server.",
            ))
            val server = vm.settings.ssh
            when {
                !vm.lock.secure && !never -> NoScreenLock()
                server == null -> ServerForm(vm)
                vm.lock.sshCovered -> LockedBlock(vm)
                else -> RegisteredServer(vm, server)
            }
            vm.ssh.error?.let { ErrorText(it) }
            Choices {
                SoftButton({ vm.screen = Screen.SSH_LOG }) { Text(tr("실행 기록", "Command log")) }
                SoftButton({ reading = true }) { Text(tr("개인정보 처리·위험 안내 보기", "Privacy & risks")) }
            }
            WhitelistSettings(vm)
        } else if (vm.settings.ssh != null) {
            Hint(tr("꺼져 있어 접속하지 않습니다. 등록한 서버는 남아 있으며, 지우려면 켠 뒤 삭제하세요.", "Off, so no connections are made. The registered server is kept. To erase it, turn SSH on and delete it."))
        }
    }
    // 잠금 화면 위에는 창을 띄우지 않는다.
    if (vm.covered) return
    if (reading) Agreement(vm, on, { reading = false }) { vm.setSshEnabled(true) }
    vm.ssh.offered?.let { HostKeyDialog(vm, it) }
}

/** 네트워크 명령(nmap·curl 등)의 대상을 허용 목록으로 제한하는 설정. 앱이 막는 벽이 아니라 사용자가 켜고 끄는 보조 장치다. */
@Composable
private fun WhitelistSettings(vm: ChatViewModel) {
    val s = vm.settings
    val mode = s.whitelistMode
    var text by remember { mutableStateOf(s.sshWhitelist.joinToString("\n")) }
    // 빈 줄을 저장된 목록에 맞춰 지우면 이어서 치는 글자가 다음 줄에 붙는다. 다른 곳에서 바뀌었을 때만 새로 채운다.
    LaunchedEffect(s.sshWhitelist) { if (allowLines(text) != s.sshWhitelist) text = s.sshWhitelist.joinToString("\n") }
    Column(verticalArrangement = Arrangement.spacedBy(Space.s)) {
        Text(tr("허용 목록 (네트워크 명령 대상)", "Allow list (network command targets)"), fontSize = TextSize.body, fontWeight = FontWeight.Medium)
        Choices {
            WhitelistMode.entries.forEach { m -> Choice(mode == m, { vm.updateSettings { it.copy(sshWhitelistMode = m.name) } }, m.label) }
        }
        if (mode == WhitelistMode.OFF) {
            Hint(tr("끄면 대상을 제한하지 않습니다(기본값).", "Off means no target restriction (default)."))
        } else {
            Field(
                value = text,
                onValueChange = { entered ->
                    text = entered
                    vm.updateSettings { it.copy(sshWhitelist = allowLines(entered)) }
                },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(tr("허용할 IP·도메인·CIDR (한 줄에 하나)", "Allowed IPs, domains, CIDRs (one per line)")) },
                placeholder = { Text("10.0.0.0/24\nexample.com\n203.0.113.5") },
                minLines = 3,
            )
            Hint(tr(
                "nmap·curl·ssh 같은 네트워크 명령의 대상만 검사합니다. 등록한 서버와 localhost는 늘 허용합니다. 셸을 완전히 해석하진 않는 보조 장치이며, 전체 차단은 자동 실행과 병렬 Worker에도 적용됩니다.",
                "Checks only the target of network commands like nmap, curl, and ssh. Your registered server and localhost are always allowed. This is a best-effort helper, not a full shell parser; Block also applies to auto-run and parallel workers.",
            ))
        }
    }
}

private fun allowLines(text: String) = text.lines().map(String::trim).filter(String::isNotEmpty)

/** 모두 읽을 수 있게 스크롤되는 안내. 동의해야만 켜진다. */
@Composable
private fun Agreement(vm: ChatViewModel, agreed: Boolean, onDismiss: () -> Unit, onAgree: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    modifier = Modifier.wideDialog(),
    properties = secretDialog(vm),
    shape = DialogShape,
    title = { Text(tr("SSH 개인정보 처리와 위험", "SSH privacy and risks")) },
    text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.l)) {
            ErrorText(tr("위험할 수 있는 점", "Risks"))
            risks(vm.lock.rules.sshNever, vm.lock.rules.autoRun).forEach { ErrorText("· $it") }
            Text(tr("개인정보 처리", "Privacy"), color = Palette.Highlight, fontSize = TextSize.body, fontWeight = FontWeight.SemiBold)
            processing.forEach { (title, text) ->
                Column(verticalArrangement = Arrangement.spacedBy(Space.s)) {
                    Text(title, fontSize = TextSize.lead, fontWeight = FontWeight.Medium, color = Palette.Text)
                    Hint(text)
                }
            }
        }
    },
    confirmButton = {
        if (agreed) TextButton(onDismiss) { Text(tr("닫기", "Close")) }
        else RiskButtons(tr("위험을 이해했고 동의함", "I understand the risks and agree"), onDismiss) {
            onAgree()
            onDismiss()
        }
    },
)

@Composable
private fun ServerForm(vm: ChatViewModel) {
    var host by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("22") }
    var user by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var guide by rememberSaveable { mutableStateOf(false) }
    val copy = rememberCopy()
    SoftButton({ guide = !guide }) { Text(if (guide) tr("준비 도우미 접기", "Hide setup help") else tr("서버 준비 도우미", "Help me set up the server")) }
    if (guide) ServerGuide()
    // 주소와 아이디가 키보드의 추천 단어로 남지 않게 한다.
    val plain = KeyboardOptions(keyboardType = KeyboardType.Password)
    Row(horizontalArrangement = Arrangement.spacedBy(Space.m)) {
        Field(
            host, { typed ->
                // 하나씩 치는 중에는 나누지 않는다.
                val parts = if (typed.length > host.length + 1) ServerSetup.address(typed) else null
                host = parts?.host ?: typed
                parts?.let {
                    user = it.user
                    port = it.port ?: port
                }
            }, Modifier.weight(LONG), label = { Text(tr("서버 주소", "Server address")) },
            placeholder = { Text("192.168.0.10") }, singleLine = true, keyboardOptions = plain,
        )
        Field(
            port, { port = it }, Modifier.weight(SHORT), label = { Text(tr("포트", "Port")) },
            singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        )
    }
    Field(user, { user = it }, Modifier.fillMaxWidth(), label = { Text(tr("아이디", "Username")) }, singleLine = true, keyboardOptions = plain)
    Field(
        password, { password = it }, Modifier.fillMaxWidth(), label = { Text(tr("비밀번호 (저장 안 함)", "Password (not stored)")) },
        supportingText = { Text(tr("비밀번호 로그인을 꺼 둔 서버는 비워 두세요.", "Leave empty if the server does not allow password login.")) },
        singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = plain,
    )
    PrimaryButton({
        vm.ssh.check(host, port, user, password)
        if (vm.ssh.working) password = ""
    }, enabled = host.isNotBlank() && user.isNotBlank() && !vm.ssh.working) {
        Text(if (vm.ssh.working) tr("접속 중", "Connecting") else tr("연결", "Connect"))
    }
    vm.ssh.manualLine?.let { line ->
        Text(tr(
            "아래 줄을 서버의 ~/.ssh/authorized_keys에 추가한 뒤, 비밀번호를 비워 둔 채 다시 연결하세요.",
            "Add the line below to ~/.ssh/authorized_keys on the server, then connect again with the password left empty.",
        ), fontSize = TextSize.body, lineHeight = TextSize.body.reading)
        SelectionContainer { Text(line, fontFamily = JetBrainsMono, fontSize = TextSize.small, lineHeight = TextSize.small.reading, color = Palette.Muted) }
        SoftButton({ copy(line) }) { Text(tr("복사", "Copy")) }
    }
    Hint(tr(
        "서버에 sshd와 gdb가 필요합니다. 처음이라면 위의 도우미로 준비하세요.",
        "The server needs sshd and gdb. If this is your first time, use the setup help above.",
    ))
}

@Composable
private fun RegisteredServer(vm: ChatViewModel, server: SshServer) {
    var deleting by remember { mutableStateOf(false) }
    Text(Ssh.target(server), fontFamily = JetBrainsMono, fontSize = TextSize.lead)
    Hint(tr(
        "채팅에서 디버깅을 부탁하면 AI가 실행할 명령을 제안합니다. 직접 실행하려면 /ssh <명령>을 입력하세요. ~/${Ssh.FOLDER} 폴더에서 시작하고 최대 ${Ssh.TIME_LIMIT}초입니다. 명령 자동 실행으로 실행한 것은 시간 제한이 없습니다.",
        "Ask for debugging help in a chat and the AI proposes a command to run. To run one yourself, type /ssh <command>. Commands start in ~/${Ssh.FOLDER} and run for at most ${Ssh.TIME_LIMIT} seconds. Commands that run automatically have no time limit.",
    ))
    if (Tailnet.isAddress(server.host)) TailscaleStatus()
    vm.ssh.checkup?.let { CheckupResult(it, Tailnet.isAddress(server.host)) }
    vm.ssh.security?.let { SecurityResult(it) { question -> vm.askInChat(question) } }
    Choices {
        SoftButton(vm.ssh::checkServer, enabled = !vm.busy && !vm.ssh.working) { Text(tr("서버 점검", "Check the server")) }
        SoftButton(vm.ssh::checkSecurity, enabled = !vm.busy && !vm.ssh.working) { Text(tr("보안 점검", "Security check")) }
        SoftButton({ deleting = true }, enabled = !vm.busy && !vm.ssh.working) {
            Text(when {
                vm.ssh.removing -> tr("삭제 중", "Deleting")
                vm.ssh.working -> tr("서버와 통신 중", "Working")
                else -> tr("서버 삭제", "Delete server")
            })
        }
    }
    ServerMapView(vm, server)
    FirewallSection(vm, server)
    if (deleting && !vm.covered) AlertDialog(
        onDismissRequest = { deleting = false },
        modifier = Modifier.dialogBorder(),
        shape = DialogShape,
        title = { Text(tr("서버를 삭제할까요?", "Delete this server?")) },
        text = { Text(tr(
            "이 기기의 서버 정보와 SSH 키, 서버에 등록한 공개키를 지웁니다. ~/${Ssh.FOLDER} 폴더와 그 안의 파일은 남습니다.",
            "This erases the server details and SSH key on this device and the public key on the server. The ~/${Ssh.FOLDER} folder and its files stay.",
        )) },
        confirmButton = {
            TextButton({
                deleting = false
                vm.ssh.remove()
            }) { Text(tr("삭제", "Delete"), color = Palette.Error) }
        },
        dismissButton = { TextButton({ deleting = false }) { Text(tr("취소", "Cancel")) } },
    )
}

/**
 * (옵션) 허용 목록을 서버에서 진짜 벽으로 만드는 방화벽 명령. 앱은 실행하지 않고, 사용자가 서버에 붙여 넣는다.
 * 기본은 접힌 상태(끔)이고, 펼쳐야 명령이 보인다. 셸에 안전한 이름의 계정일 때만 보여 준다.
 */
@Composable
private fun FirewallSection(vm: ChatViewModel, server: SshServer) {
    if (!ServerSetup.accountName.matches(server.user)) return
    var open by remember { mutableStateOf(false) }
    TextAction(if (open) tr("서버 방화벽 명령 접기", "Hide the server firewall command") else tr("더 단단히: 서버 방화벽 명령 만들기 (옵션)", "Harder wall: generate a server firewall command (optional)")) { open = !open }
    if (!open) return
    Column(verticalArrangement = Arrangement.spacedBy(Space.m)) {
        Hint(tr(
            "'${server.user}' 계정의 바깥 연결을 허용 목록과 서버 자신으로만 제한하는 iptables 명령입니다. 허용 목록이 폰에서 거르는 그물이라면, 이건 서버에서 이 계정의 연결 자체를 막는 벽이라 앱이 명령을 잘못 읽어도 통하지 않습니다. 서버에 한 번 붙여 넣으세요.",
            "An iptables command that limits outbound connections of the '${server.user}' account to your allow list and the server itself. Where the allow list is a net on the phone, this is a wall on the server that blocks the account's connections themselves, so it holds even when the app misreads a command. Paste it into the server once.",
        ))
        if (server.user == "root") ErrorText(tr(
            "root 계정이라 방화벽을 걸어도 스스로 지울 수 있어 벽이 되지 못합니다. 권한이 적은 전용 계정으로 다시 등록하세요.",
            "This is the root account, so it can remove the firewall itself and the wall does not hold. Register a dedicated account with fewer permissions instead.",
        ))
        if (vm.settings.sshWhitelist.isEmpty()) Hint(tr(
            "허용 목록이 비어 있어, 이대로 붙여 넣으면 서버 자신과 DNS 말고는 바깥 연결이 모두 막힙니다.",
            "Your allow list is empty, so this blocks every outbound connection except the server itself and DNS.",
        ))
        ServerSetup.firewallSkipped(vm.settings.sshWhitelist).takeIf { it.isNotEmpty() }?.let {
            ErrorText(tr("주소로 읽을 수 없어 뺀 줄: ${it.joinToString(", ")}", "Left out because they are not addresses: ${it.joinToString(", ")}"))
        }
        Command(ServerSetup.firewall(server.user, vm.settings.sshWhitelist), share = true)
        Hint(tr(
            "systemd와 iptables가 있는 서버(Ubuntu·Debian 등)용이며 IPv4와 IPv6을 모두 제한합니다. 재부팅하면 다시 걸립니다. 도메인은 붙여 넣을 때와 부팅할 때 한 번씩 해석하고 하위 도메인은 포함하지 않으므로, 필요하면 허용 목록에 따로 적고 다시 붙여 넣으세요. '${server.user}'에 sudo가 있으면 우회할 수 있습니다.",
            "For servers with systemd and iptables (Ubuntu, Debian, and similar); limits both IPv4 and IPv6. It is applied again on every boot. Domains are resolved when you paste it and at boot, and subdomains are not included, so add them to the allow list if needed and paste it again. If '${server.user}' has sudo it can be bypassed.",
        ))
        Meta(tr("되돌리는 명령:", "To undo it:"))
        Command(ServerSetup.firewallUndo(server.user))
    }
}

/** 병렬 작업이 알아낸 서버의 구성. SSH가 잠기면 가린다. */
@Composable
private fun ServerMapView(vm: ChatViewModel, server: SshServer) {
    val assets = vm.serverMap.of(server)
    if (assets.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    TextAction(tr("서버 지도 ${assets.size}개 ${if (open) "접기" else "펼치기"}", "${if (open) "Hide" else "Show"} the server map (${assets.size})")) { open = !open }
    if (!open) return
    if (vm.sshCovered) return LockedBlock(vm)
    Column(verticalArrangement = Arrangement.spacedBy(Space.s)) {
        remember(assets) { Evidence.tree(assets) }.forEach { (depth, asset) ->
            Column(Modifier.padding(start = (12 * depth).dp)) {
                Text("${mapKind(asset.kind)} ${asset.name}", fontFamily = JetBrainsMono, fontSize = TextSize.small, lineHeight = TextSize.small.reading, color = Palette.Text)
                if (asset.note.isNotEmpty()) Text(mapNote(asset.note), fontSize = TextSize.small, lineHeight = TextSize.small.reading, color = Palette.Muted)
            }
        }
    }
    Hint(tr("AI가 적은 것이라 틀리거나 오래됐을 수 있습니다.", "Written by the AI, so it can be wrong or out of date."))
    SoftButton({ vm.serverMap.clear() }, enabled = !vm.busy) { Text(tr("지도 지우기", "Erase the map")) }
}

/** 앱이 적은 종류와 상태는 화면의 언어로 보인다. 나머지는 모델이 적은 그대로다. */
private fun mapKind(kind: String) = when (kind) {
    Evidence.FINDING -> tr("발견", "finding")
    Evidence.FACT -> tr("사실", "fact")
    else -> kind
}

private fun mapNote(note: String) = when (note) {
    Evidence.CONFIRMED -> tr("다른 조각이 재검증함", "Confirmed by another part")
    Evidence.SEEN -> tr("근거가 실제 출력에 있음 · 재검증 안 됨", "Evidence is in the real output · not re-checked")
    Evidence.REPORTED -> tr("조각이 알린 것 · 확인 안 됨", "Reported by a part · not checked")
    else -> note
}

/** 로그인하기 전에 서버가 진짜인지 사용자가 확인한다. */
@Composable
private fun HostKeyDialog(vm: ChatViewModel, server: SshServer) = AlertDialog(
    onDismissRequest = vm.ssh::cancel,
    modifier = Modifier.wideDialog(),
    properties = secretDialog(vm),
    shape = DialogShape,
    title = { Text(tr("서버 지문 확인", "Check the server fingerprint")) },
    text = {
        Column(Modifier.heightIn(max = Width.dialog).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.l)) {
            Text(Ssh.target(server), fontFamily = JetBrainsMono, fontSize = TextSize.body)
            Text(remember(server) { Ssh.fingerprint(Base64.getDecoder().decode(server.hostKey)) }, fontFamily = JetBrainsMono, fontSize = TextSize.lead, color = Palette.Text)
            Hint(tr("서버에서 아래 명령을 실행해 나온 값과 같은지 확인하세요.", "Run the command below on the server and check that the value matches."))
            val file = if (server.hostKeyType == "ssh-rsa") "rsa" else "ecdsa"
            SelectionContainer { Text("ssh-keygen -lf /etc/ssh/ssh_host_${file}_key.pub", fontFamily = JetBrainsMono, fontSize = TextSize.small) }
            ErrorText(tr(
                "다르면 다른 서버가 끼어든 것일 수 있습니다. 등록하지 마세요. 비밀번호가 새어 나갈 수 있습니다.",
                "If it differs, another server may be impersonating yours. Do not register it, or your password could leak.",
            ))
            Hint(tr(
                "등록하면 로그인해서 이 앱의 공개키를 ~/.ssh/authorized_keys에 추가하고 ~/${Ssh.FOLDER} 폴더를 만듭니다.",
                "Registering logs in, adds this app's public key to ~/.ssh/authorized_keys, and creates the ~/${Ssh.FOLDER} folder.",
            ))
        }
    },
    confirmButton = { TextButton(vm.ssh::accept) { Text(tr("같음 · 등록", "Matches · register")) } },
    dismissButton = { TextButton(vm.ssh::cancel) { Text(tr("취소", "Cancel")) } },
)
