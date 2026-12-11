# BYD Max

Projeto Android independente para testar uma interface de central multimídia no BYD Song Pro 2025.

## Versão 0.2.0

- Velocímetro na tela principal, com GPS em primeiro plano e mostradores circular e digital.
- Simulação manual para conferir o mostrador no PC sem GPS.
- Histórico local de trechos GPS acionados pelo usuário, com duração, distância estimada e velocidade máxima. A gravação termina ao sair da tela. São guardados até 30 resumos, sem salvar coordenadas.
- Catálogo que abre Waze, Google Maps, ABRP e Spotify ou encaminha à loja.
- Diagnóstico do Android, versão de build, GPS e telas de apresentação.

## Desenvolvimento no Windows

Abra esta pasta como projeto no Android Studio. Use JDK 17, Android SDK 35 e Gradle 8.9 para o plugin Android 8.7.3. O aplicativo aceita Android 8.0 ou superior.

Com as ferramentas portáteis em `../.android-dev`, execute no PowerShell:

```powershell
.\android-dev.ps1 build
.\android-dev.ps1 devices
.\android-dev.ps1 studio
```

O APK sai em `app/build/outputs/apk/debug/app-debug.apk`. Para abrir o dispositivo virtual local `BydMaxApi35`, execute `.\android-dev.ps1 emulator`. Em outro PC, crie o dispositivo no Device Manager ou selecione um celular conectado com depuração USB. Abra **Simular** para revisar o painel e mova o controle da velocidade. Alterne os dois mostradores e confira o retorno ao GPS. Dados simulados não entram no histórico.

Para diagnosticar a central do Song Pro, abra **Diagnóstico** no BYD Max e compare o campo **Build** com a versão completa da multimídia no menu do carro. O Android Emulator serve para a interface e o GPS simulado. A integração física precisa de validação no veículo.

## Integrações com o veículo

O projeto acompanha como frentes separadas o painel de instrumentos e a navegação CarPlay, câmeras e sentinela, telemetria de combustível e recarga, climatização, launcher, automações, voz, portal remoto e funções de chave. A investigação usa interfaces disponibilizadas e documentadas para a central, o veículo e o CarPlay. O diagnóstico da versão instalada e das telas disponíveis é a primeira verificação para o Song Pro.
