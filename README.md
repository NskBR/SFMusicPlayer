<p align="center"><img src="logo.svg" width="88" alt="Logo do SFMusicPlayer"></p>

<h1 align="center">SFMusicPlayer</h1>

<p align="center"><strong>Um player de música local para Android, feito por fã do BlackPlayer.</strong></p>

> **Projeto independente e não oficial (fan-made).** O SFMusicPlayer é baseado na experiência de uso do **BlackPlayer**, especialmente na organização da biblioteca, no modo foco e nas cores que acompanham a capa. A implementação é própria, em Kotlin, Jetpack Compose e Media3. O projeto não tem vínculo com a equipe do BlackPlayer.

<p align="center">
  <a href="https://github.com/NskBR/SFMusicPlayer/releases/latest/download/SFMusicPlayer.apk"><strong>Baixar APK para Android 8 ou superior</strong></a> ·
  <a href="https://github.com/NskBR/SFMusicPlayer/releases">Histórico de versões</a>
</p>

## Por dentro do app

| Biblioteca | Modo foco | Personalização |
|:---:|:---:|:---:|
| ![Faixas com capas, artistas e miniplayer](docs/telas/faixas.png) | ![Capa em destaque, progresso e controles da faixa](docs/telas/foco.png) | ![Ajustes de desfoque, tema, cor e fonte](docs/telas/personalizacao.png) |
| **Equalizador** | **Efeitos sonoros** | **Configurações** |
| ![Equalizador de cinco bandas](docs/telas/equalizador.png) | ![Reforço de graves, reverberação e balanço](docs/telas/efeitos.png) | ![Categorias das configurações](docs/telas/configuracoes.png) |

Capturas reais das versões 0.4.7 e 0.4.9 em um emulador Android, com uma biblioteca de demonstração. Clique em uma imagem para ampliar.

## Primeiros passos

1. Instale o APK e permita o acesso às músicas do aparelho. Para rever uma permissão recusada, abra **Configurações → Permissões**.
2. Toque em uma faixa para ouvir sem sair da lista. Arraste o miniplayer para cima para abrir o **modo foco** e deslize para baixo para voltar às faixas.
3. Abra os três pontos de uma música para editar as informações, adicionar a uma playlist ou escolher o que toca a seguir.
4. Puxe para baixo no topo de qualquer aba da biblioteca para buscar músicas novas. Com as notificações permitidas, você pode acompanhar a pasta em leitura e a quantidade de novas faixas encontradas.

## Biblioteca e reprodução

Ao iniciar uma nova sessão, o miniplayer recupera a última faixa disponível, a fila e a posição salva, sem iniciar o áudio. Se a música continua tocando em segundo plano, abrir o app mantém a reprodução.

- **Início** reúne favoritos, faixas mais ouvidas, reproduções recentes e estatísticas de escuta do mês e de todo o período.
- **Faixas** permite navegar pela inicial segurando a barra lateral. Acentos acompanham a letra de origem e títulos que começam fora de A–Z e 0–9 ficam no fim.
- **Personalização** controla tema, fonte e cor de destaque. O modo Ambient usa a capa como fundo. O ajuste de desfoque requer Android 12 ou superior.
- **Áudio** permite ativar o crossfade e definir a duração e a curva de volume nas trocas automáticas e manuais. Ele vem desligado. Os efeitos disponíveis no equalizador dependem do aparelho.
- **Metadados** permite filtrar gravações e áudios do WhatsApp. A classificação combina informações do Android, pastas, nomes e tags. **Resetar metadados** descarta as edições locais selecionadas e relê os arquivos originais sem modificar o áudio.

## Atualizações e privacidade

O app verifica novas versões ao abrir (com intervalo mínimo de 15 minutos) e agenda uma consulta a cada 6 horas com conexão. O Android pode adiar a consulta em segundo plano. Se houver uma versão nova, toque no número no topo da biblioteca ou na notificação para abrir a tela de atualização. Para desativar apenas o alerta do sistema, abra **Configurações → Notificações**. O APK só é baixado quando você escolhe atualizar.

Em **Configurações → Atualizações**, o app consulta o [latest.json da última versão](https://github.com/NskBR/SFMusicPlayer/releases/latest/download/latest.json) pelos links públicos do GitHub, sem usar a API. Durante o download, você vê o progresso, a velocidade e o tamanho do APK. O app verifica pacote, versão, SHA-256 e certificado antes de solicitar a confirmação de instalação do Android.

A biblioteca é lida pelo MediaStore. Músicas, preferências e estatísticas ficam no aparelho. A consulta de atualizações e o download acessam o GitHub e seus servidores de distribuição. O compartilhamento de arquivos depende de uma ação sua.

## Desenvolvimento

Abra o projeto no Android Studio com o SDK 36. Para gerar um APK de desenvolvimento, execute na raiz do repositório

```sh
./gradlew :app:assembleDebug
```

No Windows, use `.\gradlew.bat :app:assembleDebug`. A variante de desenvolvimento usa o sufixo `.debug`, pode coexistir com `br.sf.musicplayer` e não instala atualizações de distribuição.

<details>
<summary>Publicar uma versão de distribuição</summary>

1. Incremente `versionCode` e `versionName` em `app/build.gradle.kts`.
2. Execute `./gradlew :app:assembleRelease` e assine o APK com a chave de distribuição original. Mantenha a chave e a senha fora do repositório.
3. Salve o arquivo assinado como `SFMusicPlayer.apk`. Execute `./New-Manifest.ps1 -Directory <pasta-do-apk> -Notes "Novidades da versão"` no PowerShell.
4. Publique uma release estável com a tag `vX.Y.Z` e os dois arquivos gerados, `SFMusicPlayer.apk` e `latest.json`.

</details>
