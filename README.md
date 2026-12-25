# SFMusicPlayer

Player local para Android 8 ou posterior, em Kotlin, Compose e Media3. A biblioteca usa o MediaStore. Os efeitos de áudio disponíveis dependem do aparelho.

## Instalação

[Baixar o APK](https://github.com/NskBR/SFMusicPlayer/releases/latest/download/SFMusicPlayer.apk)

A primeira versão pública usa br.sf.musicplayer e preserva a instalação experimental separada. Acesse Configurações pelo menu lateral ou pelo menu da Biblioteca.

- Em Configurações → Áudio, escolha a duração e a curva do crossfade para trocas automáticas e manuais. O recurso começa desligado.
- Em Configurações → Metadados, ajuste o filtro de mensagens do WhatsApp e gravações. Ele usa a classificação do Android, pastas, nomes e tags. A primeira leitura estabelece a referência e cada busca completa conta as músicas novas desde a última busca.
- Para atualizar a biblioteca, puxe a lista para baixo no topo de qualquer aba. Permita notificações se quiser acompanhar a leitura fora do aplicativo. O Android pode interromper a leitura se encerrar o processo.
- Resetar metadados apaga as edições locais confirmadas e relê as informações. Isso não modifica o MP3.
- Em Interface, personalize fonte, tema, cores, capas e Ambient. O desfoque ajustável requer Android 12 ou superior.
- Em Atualizar, o app consulta o arquivo latest.json da release mais recente. O APK é validado por pacote, versão, SHA-256 e certificado. A instalação depende da confirmação do Android.

## Privacidade

O aplicativo não envia biblioteca, estatísticas nem arquivos musicais. A consulta manual e o download acessam o GitHub e seus servidores de distribuição. O compartilhamento de arquivos é iniciado pelo usuário. As preferências e estatísticas ficam no aparelho.

## Desenvolvimento

Abra o projeto no Android Studio com SDK 36. Execute ./gradlew :app:assembleDebug para a variante de desenvolvimento, que usa o sufixo .debug e não instala atualizações de distribuição.

Para uma release, incremente versionCode e versionName em app/build.gradle.kts, execute ./gradlew :app:assembleRelease e assine o APK com a chave de distribuição original. A chave e a senha ficam fora deste repositório. Publique uma release estável com tag vX.Y.Z contendo SFMusicPlayer.apk e latest.json gerado a partir do APK assinado por New-Manifest.ps1. O aplicativo usa os links públicos de download, sem API do GitHub.

