# Alerta Tornado Cambé-PR (Android 7.0+)

App Android (Kotlin) que monitora o clima de **Cambé-PR (-23.2756, -51.2783)** na Open-Meteo, estima uma
**probabilidade experimental de tornado (%)** e dispara um alerta estilo Defesa Civil/EAS — inclusive com a
tela apagada — com configuração atualizável remotamente (sem reinstalar o APK).

> ⚠ É uma estimativa experimental baseada em indicadores (CAPE, rajadas, chuva, pressão...). Não enxerga
> cisalhamento nem radar. **Não substitui** os alertas oficiais (Defesa Civil 199 / SMS 40199, INMET, SIMEPAR).

## Estrutura

```
CambeTornadoAlert/
├── settings.gradle.kts · build.gradle.kts · gradle.properties
├── gradle/wrapper/gradle-wrapper.properties
├── remote-config/remote_config.json          ← JSON de exemplo para hospedar
└── app/
    ├── build.gradle.kts
    └── src/main/
        ├── AndroidManifest.xml
        ├── res/raw/alerta.mp3                ← seu MP3 do alerta
        ├── res/layout/activity_main.xml · activity_alert.xml
        ├── res/drawable/ic_warning.xml · ic_launcher.xml
        └── java/br/com/cambe/tornadoalert/
            ├── TornadoApp.kt            Application (canais + watchdog)
            ├── MainActivity.kt          painel, permissões, Test Alert, URL da config remota
            ├── AlertActivity.kt         tela vermelha de emergência + OK / DISPENSAR
            ├── MonitorService.kt        serviço em primeiro plano (notificação fixa)
            ├── MonitoringEngine.kt      ciclo: config → clima → estimativa → alerta
            ├── WeatherRepository.kt     Open-Meteo (current + hourly CAPE/pressão)
            ├── TornadoEstimator.kt      modelo logístico calibrado p/ Sul do Brasil
            ├── AlertDispatcher.kt       DND, tela, notificação full-screen, áudio, vibração
            ├── AlertPlayer.kt           MediaPlayer em USAGE_ALARM + vibração + volume máx.
            ├── DndChecker.kt            getCurrentInterruptionFilter()
            ├── RemoteConfig.kt · ConfigRepository.kt · AudioAssetSync.kt   (config remota + cache + OTA de áudio)
            ├── AlarmScheduler.kt · AlarmReceiver/BootReceiver/DismissReceiver (Receivers.kt)
            ├── Recovery.kt · WatchdogWorker.kt   (rede de segurança)
            └── Models.kt · Prefs.kt · MonitorState.kt · NotificationHelper.kt · WeatherCodes.kt
```

## Como compilar o APK

**Opção A — Android Studio (mais fácil):** `File ▸ Open` na pasta do projeto, aguarde o Sync e use
`Build ▸ Build APK(s)`. O Studio baixa o Gradle/SDK necessários.

**Opção B — linha de comando** (JDK 17 + Android SDK 34 instalados, `ANDROID_HOME` definido):

```bash
cd CambeTornadoAlert
gradle wrapper --gradle-version 8.7     # gera gradlew (uma vez; precisa do Gradle instalado)
./gradlew assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

## Instalar via ADB

```bash
adb devices                                   # aparelho com Depuração USB ligada
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Permissões/otimizações úteis via ADB (opcional — o app também pede dentro da tela):

```bash
PKG=br.com.cambe.tornadoalert
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS          # Android 13+
adb shell dumpsys deviceidle whitelist +$PKG                            # isenta do Doze
adb shell cmd appops set $PKG SCHEDULE_EXACT_ALARM allow                # Android 12+
adb shell cmd appops set $PKG USE_FULL_SCREEN_INTENT allow              # Android 14+
adb shell am start -n $PKG/.MainActivity
```

Testar Doze: `adb shell dumpsys battery unplug && adb shell dumpsys deviceidle force-idle`
(volte com `adb shell dumpsys deviceidle unforce && adb shell dumpsys battery reset`).

## Primeiro uso
1. Abra o app ▸ **Configurar próxima permissão** (repita até tudo ficar ✔).
2. **Iniciar monitoramento** (aparece a notificação fixa).
3. **Test Alert** dispara o alerta com a telemetria real atual (marcado como TESTE).
   Se a Open-Meteo estiver inacessível, nenhum alerta é simulado — o app mostra o erro.

## Configuração remota (sem reinstalar)
1. Hospede `remote-config/remote_config.json` em qualquer URL **HTTPS** (GitHub Pages/raw, S3, seu servidor).
2. No app, cole a URL e toque **Salvar URL e sincronizar** (ou defina `DEFAULT_REMOTE_CONFIG_URL` em `app/build.gradle.kts`).
3. O app consulta a URL a cada `configPollMinutes` (com ETag), valida/limita os valores e guarda o último JSON
   válido em cache — offline ou com JSON inválido, continua com o último bom (ou os padrões embutidos).

Campos: intervalos de checagem (normal/rápido), limiares de risco, limiar e cooldown de alerta, textos
(`{prob} {gust} {wind} {pressure} {condition} {level} {cape} {city}`), áudio (loop, tempo máx., volume,
`customUrl` para trocar o MP3 por OTA), feature flags (áudio, vibração, tela cheia, botão de teste,
liga/desliga remoto) e parâmetros do estimador (probabilidade-base, escala dos pesos, teto).
Aumente `configVersion` a cada edição para acompanhar qual versão está ativa (aparece na tela principal).
Obs.: o GitHub raw tem cache de ~5 min.

## Como o requisito de DND funciona
`AlertDispatcher.raise()` lê `NotificationManager.getCurrentInterruptionFilter()`:
- `INTERRUPTION_FILTER_ALL` → toca `alerta.mp3` no fluxo de alarme em volume máximo + vibra.
- Qualquer outro (prioridade, só alarmes, silêncio total) → **sem som e sem vibração**; só notificação
  visual (canal sem som) e a tela de alerta.

## Notas de compatibilidade (Android 7 → 15)
- **7.0/7.1:** sem canais de notificação → som/vibração no builder; foreground service clássico; Doze-on-the-go
  tratado com `setExactAndAllowWhileIdle`/`setAndAllowWhileIdle` + pedido de isenção de bateria.
- **8.0+:** canais (`monitor_status`, `alert_silent`, `alert_loud`); `startForegroundService`.
- **12+:** iniciar serviço em primeiro plano em background é proibido → `Recovery` cai para checagem direta;
  `BOOT_COMPLETED` e alarmes exatos têm exceção. **13+:** `POST_NOTIFICATIONS`. **14+:** tipo `specialUse`
  declarado + `USE_FULL_SCREEN_INTENT` precisa ser concedido (tela "Alerta em tela cheia").
- Fabricantes agressivos (Xiaomi, Huawei, Samsung, Oppo...) podem matar o serviço: ative "Início automático"
  e "Sem restrições de bateria" para o app nas configurações do sistema.
- A estimativa roda a cada `checkIntervalSeconds` (padrão 10 min; 3 min com risco ≥ moderado). Em Doze profundo
  o Android limita alarmes a ~1 por 9 min, salvo apps isentos de otimização de bateria.
