package com.nodus.app

enum class Screen { CHAT, SETTINGS, MEMORY, ABOUT, SSH_LOG, CVE }

enum class AlertAction { NONE, SETTINGS, TOP_UP }

/** 화면 가운데에 띄울 알림. 새 알림이 이전 알림을 대신한다. */
data class Alert(val message: String, val action: AlertAction = AlertAction.NONE, val isError: Boolean = true)
