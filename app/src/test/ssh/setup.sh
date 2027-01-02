#!/bin/bash
# SSH 테스트용 서버 8대(127.0.0.1:2201~2208)와 계정을 만들고 띄운다. 여러 번 돌려도 된다.
# 계정을 만들므로 root가 필요하다. 개인 컴퓨터가 아니라 버려도 되는 컨테이너에서만 돌린다.
# 계정 이름, 포트마다 다른 설정, 비밀번호는 테스트가 그대로 쓴다. 외부에서는 접속할 수 없다.
set -eu
[ "$(id -u)" = 0 ] || { echo "root로 실행하세요."; exit 1; }
DIR=/tmp/nodus-sshd
command -v sshd >/dev/null || [ -x /usr/sbin/sshd ] || { apt-get update -q; apt-get install -y -q openssh-server; }
command -v tcsh >/dev/null || apt-get install -y -q tcsh
mkdir -p $DIR /run/sshd
chmod 755 $DIR

account() { # 이름 비밀번호 [셸]
  id "$1" >/dev/null 2>&1 || useradd -m -s "${3:-/bin/bash}" "$1"
  echo "$1:$2" | chpasswd
  chmod 750 "/home/$1"
}
account nuser 'pa ss"$w0rd'
account nkey 'pa ss"$w0rd'
account nfish pw2 /bin/tcsh
for u in nroot0 ndrop nwhole nstall nflood; do account $u pw3; done
account nui 'uipw!9'
for i in $(seq 2 28); do account nui$i 'uipw!9'; done
account nui26 'pa ss"$w0rd'
# 로그인할 때 아무 말이나 하는 서버
grep -q EARLY-NOISE /home/nuser/.bashrc || { sed -i '1i echo EARLY-NOISE' /home/nuser/.bashrc; echo 'echo WELCOME; echo NODUS-FAKE' >> /home/nuser/.bashrc; }

for n in 1 2; do
  [ -f $DIR/kecdsa$n ] || ssh-keygen -q -t ecdsa -N '' -f $DIR/kecdsa$n
  [ -f $DIR/krsa$n ] || ssh-keygen -q -t rsa -b 3072 -N '' -f $DIR/krsa$n
  [ -f $DIR/ked25519$n ] || ssh-keygen -q -t ed25519 -N '' -f $DIR/ked25519$n
done

server() { # 포트 PAM 비밀번호로그인 창입력로그인 "호스트 키" [더 넣을 설정]
  {
    printf '%s\n' "Port $1" "ListenAddress 127.0.0.1" "PidFile $DIR/p$1" "UsePAM $2" "PasswordAuthentication $3" \
      "KbdInteractiveAuthentication $4" "PermitRootLogin yes" "StrictModes yes" "MaxStartups 100:30:200" "LogLevel VERBOSE"
    for k in $5; do echo "HostKey $DIR/$k"; done
    echo "${6:-}"
  } > $DIR/c$1
  [ -f $DIR/p$1 ] && kill -0 "$(cat $DIR/p$1)" 2>/dev/null || /usr/sbin/sshd -f $DIR/c$1 -E $DIR/l$1
}
ALL="kecdsa1 krsa1 ked255191"
server 2201 no yes no "$ALL"
server 2202 no yes no kecdsa2                                             # 호스트 키가 바뀐 서버
server 2203 yes no yes krsa1                                              # 비밀번호를 창으로 묻는 서버
server 2204 no yes no ked255191                                           # 앱이 모르는 호스트 키만 있는 서버
server 2205 no no no kecdsa1                                              # 비밀번호 로그인을 막은 서버
server 2206 no yes no kecdsa1 "PubkeyAuthentication no"                   # 키 로그인을 막은 서버
server 2207 no yes no kecdsa1 "AuthenticationMethods publickey,password"  # 두 단계로 로그인하는 서버
server 2208 no yes no "$ALL" "MaxSessions 1"                              # 한 연결에서 명령을 하나만 허용하는 서버
sleep 1
for p in $(seq 2201 2208); do kill -0 "$(cat $DIR/p$p)" || { echo "포트 $p 실패: $(tail -1 $DIR/l$p)"; exit 1; }; done
echo "SSH 테스트 서버 준비됨 (2201~2208)"
