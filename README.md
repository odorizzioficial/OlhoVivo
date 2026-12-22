# OlhoVivo

App Android nativo (Kotlin + Jetpack Compose + Material 3) para ver suas **câmeras IP ao vivo**, sem anúncios e sem depender dos apps dos fabricantes. Funciona com **ICSee, Yoosee, Xmeye, Intelbras** e qualquer câmera **ONVIF** (Hikvision, Dahua, TP-Link Tapo e muitas outras). Abre direto, sem conta nem cadastro: as câmeras ficam só no seu celular, criptografadas.

## 📹 Câmeras

- Lista com a imagem **ao vivo** de cada câmera, selo **AO VIVO**, resolução real (720p, 1080p, 2K, 4K) e filtros por marca.
- **Abre na hora**: a última imagem de cada câmera aparece enquanto o vídeo conecta, e o som só é pedido à câmera quando você liga o alto-falante.
- **Câmeras de duas lentes**: na lista, dois toques na lente de cima ou na de baixo abrem só aquela lente. Na tela cheia, em pé as lentes ficam uma sobre a outra; deitado, uma ao lado da outra. Dá para trocar entre "Ambas", "Lente de cima" e "Lente de baixo".
- **Tela cheia** (abre em pé; o botão de girar deita a tela) com som, foto (salva em *Imagens/OlhoVivo*) e troca **HD/SD sem tela preta**: a outra qualidade conecta por trás e só entra quando já tem imagem.
- **Controle PTZ** (girar e zoom) nas câmeras motorizadas, por ONVIF: segure a seta para mover e solte para parar.
- **Reconexão automática** quando a câmera cai, com o motivo em português (senha errada, câmera fora do ar, formato não suportado).
- **Lista leve**: na lista o app usa o fluxo secundário da câmera (menor) e na tela cheia usa a qualidade máxima. Economiza Wi-Fi e bateria.
- O vídeo para quando o app vai para o fundo e volta sozinho quando você retorna.

## 🎛️ Tela da câmera (estilo ICSee)

- **Em pé**: vídeo em cima (lentes uma sobre a outra), barra de controles embaixo e os blocos de função.
- **Barra**: falar pela câmera, som, **gravar vídeo** (MP4 em *Filmes/OlhoVivo*), foto, qualidade **UHD / FHD / SD** (cada toque troca; aparecem as que a câmera oferece), zoom com pinça e tela cheia.
- **Blocos**: PTZ, Tela (Ambas → Tela 1 → Tela 2), Visão noturna (Automática / Colorida / Infravermelho), Luz branca, Alarme sonoro, Rastreamento de movimento e Ronda. As configurações ficam na engrenagem lá em cima. Só aparecem as funções que a câmera tem.
- **PTZ sem atraso**: nas câmeras ICSee/Xmeye o app usa o **protocolo nativo (NETIP, porta 34567)**, o mesmo do app ICSee, com uma conexão fixa e comandos em fila. Nas outras, ONVIF.
- **Configurações da câmera** (engrenagem), por categoria: configuração básica (dia/noite, sensibilidade, espelhar, WDR, luz branca), vínculo (IP/senha), armazenamento, gravação no cartão, alarme inteligente (movimento, pessoas, alarme sonoro, rastreamento), vídeo e áudio (compressão, quadros, qualidade, microfone da câmera), rede, data e hora, **configurações avançadas** (todas as opções que a câmera expõe, editáveis), sobre o dispositivo e reiniciar.
- Câmeras só ONVIF: brilho, contraste, saturação, nitidez, dia/noite, hora, reinício e informações.

## ➕ Adicionar câmera

Três caminhos, todos terminam num teste com a **imagem ao vivo antes de salvar**:

1. **Rede Wi-Fi**: procura as câmeras sozinho, de três jeitos ao mesmo tempo:
   - ONVIF WS-Discovery (Intelbras, Hikvision, Dahua, Tapo, Yoosee, ICSee...);
   - busca NETIP das ICSee/Xmeye, que respondem com o número de série;
   - varredura rápida da porta RTSP 554 para pegar o que sobrar.
2. **QR Code**: lê a etiqueta da câmera pela câmera do celular (sem pedir permissão de câmera) ou por uma foto da galeria. O código é usado para reconhecer a câmera certa na sua rede. QR de compartilhamento da nuvem (ex.: ICSee `d.jfapp.net/...shareKey=`) não traz IP: o app procura as câmeras dessa marca na rede.
3. **IP manual**: nome, marca, IP, porta, usuário e senha. Tem opções avançadas de porta ONVIF e canal (para DVR/NVR) e aceita URL RTSP personalizada.

O app primeiro pergunta à câmera por **ONVIF**, que já informa o fluxo principal, o fluxo leve e se tem PTZ. Se o ONVIF não responder, ele usa o **endereço RTSP padrão do fabricante**.

| Marca | Usuário / senha | Endereço usado sem ONVIF |
|---|---|---|
| Intelbras (Mibo / iM / VIP) | `admin` + senha do dispositivo | `/cam/realmonitor?channel=1&subtype=0` |
| ICSee / Xmeye | `admin` + senha (vazia de fábrica) | `/user=…&password=…&channel=1&stream=0.sdp` |
| Yoosee | `admin` + senha RTSP do app Yoosee | `/onvif1` |
| Hikvision / EZVIZ | `admin` + senha / código da etiqueta | `/Streaming/Channels/101` |
| TP-Link Tapo | "Conta da câmera" criada no app Tapo | `/stream1` |
| Outras | ONVIF automático ou URL RTSP colada | — |

## 🔐 Segurança

- **Sem conta e sem nuvem**: o app abre direto e nada sai do seu celular.
- **Bloqueio opcional**: digital, rosto ou senha do celular (BiometricPrompt) e/ou um **PIN só do OlhoVivo** (4 a 8 números, guardado como hash). Pede de novo depois de 30 s fora do app (dá para desligar).
- A lista de câmeras e as senhas ficam num arquivo **criptografado com AES-256-GCM**, com a chave no **Android Keystore**.

## 📺 Vídeo nativo (ICSee / Xmeye)

Nas câmeras ICSee/Xmeye a tela da câmera usa o **protocolo nativo (NETIP, porta 34567)**, o mesmo do app ICSee: os quadros vão direto para o decodificador de hardware e aparecem assim que ficam prontos, sem buffer de rede. A imagem acompanha o PTZ sem travar. Se o vídeo nativo não abrir, o app cai sozinho para RTSP. Dá para desligar em Ajustes.

## 🪟 Câmera flutuante

Aperte **volume + e volume − juntos** em qualquer tela: abre um menu para escolher a câmera e a lente (1, 2 ou ambas). A câmera fica numa janela por cima de tudo: arraste para mover, **pinça para mudar o tamanho**, dois toques para SD ⇄ HD. Posição e tamanho ficam salvos. Usa um serviço de acessibilidade que só percebe os botões de volume (não lê a tela). Ativar em Ajustes → Câmera flutuante.

## 🖼️ Mídia

- **No celular**: fotos e vídeos tirados no app (Imagens/Filmes → OlhoVivo), com visualizador, excluir e **compartilhar o arquivo original** (qualidade máxima) no WhatsApp, Instagram etc.
- **Cartão da câmera** (ICSee/Xmeye): lista as gravações do cartão por dia, baixa e **converte para MP4 sem recomprimir** (mesma qualidade gravada, sem som).

## 🔄 Atualização automática (em Ajustes → Atualizações)

Igual ao Fecha Tudo Plus: o app consulta o **último release do GitHub** (`odorizzioficial/OlhoVivo`), baixa o APK e entrega ao instalador do Android. Você só confirma na janela do sistema.

- Procura sozinho ao abrir o app, no máximo a cada 12 horas.
- **Só no Wi-Fi** (opcional), para não gastar dados móveis.
- Aviso por notificação quando sai versão nova e "OlhoVivo atualizado, toque para abrir" depois de instalar.

## ⚙️ Ajustes

Bloqueio (biometria/PIN), câmera flutuante, vídeo nativo, bloquear ao sair, 1 ou 2 câmeras por linha, lista leve, RTSP por TCP, começar sem som, tema (sistema, claro ou escuro) e cores do papel de parede (Android 12+).

---

## 🛠️ Como compilar

Requisitos: **Android Studio** (Ladybug ou mais novo), JDK 17. O app roda do **Android 8.0 (API 26)** ao **Android 15**.

### Compilar

Abra a pasta no Android Studio, espere o Gradle sincronizar e rode no celular. O APK sai com o nome `OlhoVivo-<versão>-<tipo>.apk`.

---

## 🚀 Publicar no GitHub

O repositório já vem com `.gitignore` (a chave `.jks` e o `local.properties` nunca sobem) e com o workflow **`.github/workflows/release.yml`**.

1. Crie o repositório **OlhoVivo** na sua conta e envie a pasta (pelo GitHub Desktop, como nos outros apps).
2. Em **Settings → Secrets and variables → Actions**, crie os secrets:
   | Secret | O que é |
   |---|---|
   | `KEYSTORE_BASE64` | sua `.jks` em base64 (`base64 -w0 minha-chave.jks`) |
   | `KEYSTORE_PASSWORD` | senha da keystore |
   | `KEY_ALIAS` | alias da chave |
   | `KEY_PASSWORD` | senha da chave |
3. Para lançar uma versão: suba `versaoApp` e `versaoCodigo` em `app/build.gradle.kts`, faça o commit e crie a tag (ex.: `v1.0.1`). O GitHub compila, assina e cria o release com o APK. Todos os celulares com o OlhoVivo encontram a atualização sozinhos.

> Sempre assine com a **mesma chave**: o Android só aceita atualizar o app se a assinatura for igual.

Se preferir gerar o APK no Android Studio (*Build → Generate Signed App Bundle / APK*), é só anexar o `.apk` num release do GitHub com a tag `vX.Y.Z`.

---

## ❓ Perguntas comuns

**Funciona fora de casa?** O OlhoVivo fala direto com a câmera pela rede, sem a nuvem chinesa dos fabricantes (o "P2P" do ICSee/Yoosee é fechado). Para ver de fora, use uma VPN como o **Tailscale** ou **WireGuard** (no roteador ou num aparelho ligado em casa). Não abra portas da câmera no roteador.

**A câmera não aparece na busca.** Confira se o celular está no mesmo Wi-Fi (não na rede de visitantes) e use o IP manual. O IP aparece no app antigo da câmera ou na lista de aparelhos do roteador.

**Imagem cinza ou travando.** Deixe **RTSP por TCP** ligado em Ajustes. Se o celular não decodificar H.265, troque a câmera para H.264 no app do fabricante.

**Senha errada na Yoosee.** A Yoosee usa uma senha própria para RTSP/visitante, definida no app Yoosee em *Configurações → Segurança*.

---

## 📦 Bibliotecas

- **AndroidX Media3 / ExoPlayer** (RTSP, H.264/H.265, AAC/G.711) · Apache License 2.0
- **Jetpack Compose + Material 3** · Apache License 2.0
- **AndroidX Biometric** · Apache License 2.0
- **ZXing** (QR Code) · Apache License 2.0
- **Google Code Scanner e ML Kit Barcode** (QR Code) · Termos do Google Play Services

## 📄 Licença

MIT © 2026 Odorizzi ([@odorizzioficial](https://www.youtube.com/@odorizzioficial))
