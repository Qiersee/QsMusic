# QsMusic

<details>
<summary>🌐 Português · Escolher idioma / Languages</summary>

[简体中文](../../README.md) · [繁體中文](zh-Hant.md) · [English](en.md) · [日本語](ja.md) · [한국어](ko.md) · [Français](fr.md) · [Deutsch](de.md) · [Español](es.md) · [Русский](ru.md) · **Português**

</details>

O projeto é recente. Continuamos a aprimorá-lo e algumas funções ainda precisam de ajustes.

Suas músicas favoritas estão espalhadas por vários serviços? O QsMusic reúne busca, playlists, favoritos e reprodução em um único aplicativo Android.

## Telas

| Início | Em reprodução | Letras bilíngues | Favoritos por serviço |
| :---: | :---: | :---: | :---: |
| ![Início](../../screenshots/home.png) | ![Em reprodução](../../screenshots/player.png) | ![Letras bilíngues](../../screenshots/lyrics.png) | ![Favoritos por serviço](../../screenshots/favorites.png) |
| **Artista** | **Faixas do álbum** | **Estatísticas** | **Ajustes** |
| ![Artista](../../screenshots/artist.png) | ![Faixas do álbum](../../screenshots/album.png) | ![Estatísticas](../../screenshots/listening-stats.png) | ![Ajustes](../../screenshots/settings.png) |

## Ouvir música

- **Busca integrada** — Pesquise músicas, álbuns ou artistas e filtre os resultados por serviço.
- **Biblioteca** — Veja playlists, favoritos e músicas recentes. Escolha o que aparece na tela inicial e em que ordem.
- **Reprodução e letras** — Acompanhe as letras sincronizadas, ajuste o tempo, organize a fila ou programe o desligamento.
- **Descobrir músicas** — Identifique a música que está tocando e receba recomendações com base no histórico local.

Os serviços disponíveis por padrão são NetEase Cloud Music, QQ Music, KuGou Music, Apple Music e YouTube Music. As imagens também mostram a integração opcional com o Spotify. Login, busca, reprodução e biblioteca variam conforme o serviço, as permissões da conta, a assinatura, a região e o dispositivo.

## Idioma da interface

O aplicativo oferece dez idiomas e segue o sistema por padrão. Para mudar, acesse **Eu → Ajustes → Idioma do app**. Títulos, nomes de artistas, playlists pessoais e letras originais não são traduzidos.

## Requisitos

Android 13 ou posterior. Alguns serviços usam o WebView do sistema para login e reprodução.

### Compilar o código-fonte

Instale o JDK 21 e o Android SDK Platform 37.2. Abra a pasta raiz do projeto no Android Studio ou defina `ANDROID_HOME` com o caminho do SDK e execute o comando abaixo na raiz.

```sh
./gradlew :app:assembleDebug
```

No Windows, execute `.\gradlew.bat :app:assembleDebug`. O APK fica em `app/build/outputs/apk/debug/app-debug.apk`.

### Spotify (desativado por padrão)

1. Em **Eu → Ajustes → Contas**, toque em Spotify e leia o aviso. A [política do Spotify](https://developer.spotify.com/policy) restringe a integração com outros serviços de música e letras. Um Client ID pessoal não concede autorização para integrar ou distribuir.
2. No [painel de desenvolvedores do Spotify](https://developer.spotify.com/dashboard), cadastre `http://127.0.0.1:8989/login` como URI de redirecionamento do seu aplicativo.
3. Somente com as permissões necessárias, insira seu Client ID de 32 caracteres, marque a caixa de confirmação, ative o Spotify e faça login na página de autorização. Nunca digite um Client Secret, token ou senha no campo do ID.
4. Toque na caixa à esquerda do Spotify e confirme a desativação para remover o ID e os tokens do dispositivo. Desative o Spotify antes de trocar o ID. Sair da conta mantém o ID.

## Dados e permissões

O dispositivo armazena a sessão, as preferências, o histórico e parte da biblioteca em cache. Após o login, playlists e favoritos podem ser sincronizados em segundo plano. Busca, reprodução, letras e capas usam serviços externos. Algumas consultas enviam títulos e nomes de artistas a outras plataformas.

O reconhecimento de músicas pede acesso ao microfone ou ao áudio do sistema conforme o modo escolhido. O aplicativo calcula a impressão digital acústica no dispositivo e a envia ao Shazam. Capture apenas áudio autorizado. Remova dados da conta, códigos QR de login, cookies e tokens antes de compartilhar capturas de tela ou registros.

## Aviso legal

O QsMusic é um cliente independente e não oficial, sem vínculo, representação ou endosso das plataformas. Não concede direitos sobre músicas, assinaturas ou acesso a conteúdo pago. Músicas, letras, capas, marcas e demais conteúdos de terceiros pertencem aos respectivos titulares.

Use somente contas e conteúdos autorizados. Respeite as leis e os termos de cada serviço. Salvar uma capa não concede direitos de republicação, uso comercial ou sublicenciamento.

Mudanças em APIs ou sites externos podem prejudicar o login, a reprodução, o acesso à conta e a sincronização. Alterar favoritos e playlists pode modificar a conta do serviço diretamente. Faça backup dos dados importantes.

O software é fornecido no estado em que se encontra. Nos limites da lei, os autores e colaboradores não garantem disponibilidade, precisão ou adequação a uma finalidade específica e não respondem por perdas decorrentes do uso ou da impossibilidade de uso. Direitos e responsabilidades obrigatórios permanecem em vigor.

## Licença

O código próprio do QsMusic usa a [licença MIT](../../LICENSE). As imagens ilustram a interface. Capas, letras, fotos de artistas e logotipos não estão cobertos pela licença. Componentes e materiais de terceiros mantêm suas licenças. Consulte os [avisos de terceiros](../../THIRD_PARTY_NOTICES.md).

A IA participou da criação de grande parte deste projeto.
