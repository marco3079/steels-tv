# Steel's TV

Tela inicial (launcher) leve para Android TV / Google TV, feita para TVs com pouca memória.
Sem anúncios, sem recomendações, sem bibliotecas: o APK tem cerca de 40 KB e usa por volta de 45 MB de RAM.

![Início](docs/inicio.png)

| Apps | Configurações |
|---|---|
| ![Apps](docs/apps.png) | ![Configurações](docs/configuracoes.png) |

## O que tem

- **Início** com seus apps de streaming e os abertos recentemente.
- **Filmes**, **Séries** e **Apps**: atalhos para o que está instalado.
- **Configurações** no mesmo visual; cada bloco abre a tela correspondente do sistema.
- **Atualização** pela própria TV: compara o commit instalado com o último publicado aqui, mostra o que mudou e instala.
- **Correção do som mudo ao ligar**: em algumas TVs o Google Assistente silencia o áudio quando a TV entra em espera e nem sempre devolve; o launcher devolve o som quando a tela liga e ao abrir um app logo em seguida.

## Instalar

Você precisa de um computador na mesma rede da TV.

1. Na TV: **Configurações > Sistema > Sobre** e clique 7 vezes em **Build** (ou "Versão do Android TV") para liberar as Opções do desenvolvedor.
2. Em **Opções do desenvolvedor**, ligue a **Depuração USB**.
3. Descubra o IP da TV em **Configurações > Rede e Internet**.
4. No Windows, abra o PowerShell nesta pasta e rode (troque o IP):

```powershell
.\instalar.ps1 -Ip 192.168.0.50
```

Na primeira vez a TV mostra um aviso pedindo para permitir a depuração: marque "Sempre permitir" e confirme.

O instalador baixa o ADB do Google (se você não tiver), baixa o APK da [última versão](../../releases/latest), instala, define o Steel's TV como tela inicial e desativa a tela inicial do Google (a maioria das TVs ignora a troca enquanto ela está ativa). Use `-ManterTelaOriginal` para não desativar.

Em Linux ou Mac, com o `adb` instalado:

```bash
curl -L -o SteelsTV.apk https://github.com/marco3079/steels-tv/releases/download/latest/SteelsTV.apk
adb connect IP_DA_TV:5555
adb install -r SteelsTV.apk
adb shell appops set br.steels.tv REQUEST_INSTALL_PACKAGES allow
adb shell pm disable-user --user 0 com.google.android.tvlauncher
adb shell input keyevent HOME
```

### Desfazer

```powershell
.\restaurar.ps1 -Ip 192.168.0.50
```

Isso reativa a tela inicial original e remove o Steel's TV. Uma restauração de fábrica da TV também desfaz tudo.

## Atualizar

Na TV: **Configurações > Atualização**. A tela mostra a versão instalada e a última do GitHub; se houver novidade, **Atualizar agora** baixa e instala. Quando há versão nova, aparece também um aviso no topo da tela inicial.

A versão é o commit. A cada commit no ramo `main`, o GitHub Actions compila o APK, assina e publica na release [`latest`](../../releases/tag/latest) junto com um `versao.json` (commit, número, data e mensagem). A TV compara o commit com que foi compilada com o desse arquivo.

Se o sistema bloquear a instalação, permita em **Configurações > Apps > Acesso especial a apps > Instalar apps desconhecidos > Steel's TV** (o instalador já faz isso pelo ADB).

## Personalizar

O layout inteiro está em [`src/br/steels/tv/Home.java`](src/br/steels/tv/Home.java):

- `FAV`: os apps e a ordem da linha "Seus Apps".
- `MOVIES` e `SERIES`: o que aparece em Filmes e Séries.
- `res/values/strings.xml`: o nome e a frase da tela inicial.

Faça um fork, mude e dê commit: o GitHub Actions do seu fork publica o seu APK, e a TV passa a atualizar a partir dele (o repositório fica gravado no APK na hora da compilação).

Para as atualizações instalarem por cima, todas as versões precisam da mesma chave de assinatura. No seu fork, crie uma e guarde nos segredos do repositório:

```bash
keytool -genkeypair -keystore release.keystore -alias steels -keyalg RSA -keysize 2048 -validity 12000
base64 -w0 release.keystore   # valor do segredo KEYSTORE_B64
# a senha da chave vai no segredo KEYSTORE_PASS
```

Sem os segredos, o APK sai assinado com uma chave de teste criada a cada compilação e a atualização pela TV falha.

## Compilar no seu computador

Não usa Gradle; o [`build.sh`](build.sh) chama `aapt2`, `javac`, `d8`, `zipalign` e `apksigner`.

- **Linux/Mac**: JDK 17 e Android SDK com `ANDROID_HOME` definido; rode `bash build.sh`.
- **Windows (Git Bash)**: coloque em `%LOCALAPPDATA%\steels-tv-sdk` um `jdk-17*` e uma pasta `android-11` com o conteúdo do build-tools 30.0.3 e o `android.jar` da plataforma 30; rode `bash build.sh`.

## Limitações

- O launcher não consegue ler o "continuar assistindo" dos apps de streaming (o Android só libera isso para a tela inicial de fábrica); por isso a linha mostra os apps abertos recentemente.
- A busca abre a busca do sistema, quando a TV tem uma.
- As telas de ajuste (rede, imagem, som) continuam sendo as do sistema; só o menu que leva até elas é do launcher.
- Testado em uma TCL com Android TV 11, 1 GB de RAM e tela 1280x720.

## Animes (AniList)

- **Calendário**: episódios dos próximos 7 dias, com horário, número do episódio e em quais plataformas passam.
- **Animes**: busca, favoritos e avisos de episódio novo e de temporada nova dos favoritos.
- **Assistir**: a tela do anime tem "Assistir no <app>" e a lista de episódios; cada um abre o app oficial
  que estiver instalado na TV (Crunchyroll, Netflix, Prime Video, Disney+, YouTube…), na sua conta. O launcher
  não toca vídeo nem extrai nada de site nenhum. O mapa plataforma → app fica em `src/br/steels/tv/Platforms.java`.
- **Conta do AniList** (opcional): importa favoritos e a lista "Assistindo" e permite marcar episódio como assistido.
  Para ligar o login no seu fork: crie um cliente em <https://anilist.co/settings/developer> com a Redirect URL
  `https://SEU_USUARIO.github.io/steels-tv/anilist.html`, ative o GitHub Pages na pasta `/docs` e coloque o
  número do Client ID em `res/values/strings.xml` (`anilist_client_id`). O login é feito pelo celular, no site do AniList.

Os horários usam o relógio da TV: confira se o fuso horário dela está certo.
