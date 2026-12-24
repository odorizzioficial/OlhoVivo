# Política de Privacidade do OlhoVivo

Última atualização: 24 de dezembro de 2026

O OlhoVivo é um app gratuito, sem anúncios, para ver câmeras IP.

## O que o app guarda

- As câmeras que você adiciona (nome, endereço, usuário, senha, número de série) e os ajustes do app ficam **no seu celular**.
- Se o backup automático estiver ligado, uma cópia fica na pasta `Download/OlhoVivo Backup` do seu celular.

## Conta Google (opcional)

Se você escolher **Entrar com o Google**, o app pede só:

- seu nome e e-mail, para mostrar qual conta está conectada;
- acesso à **pasta oculta do próprio app no seu Google Drive** (`drive.appdata`).

O app usa essa pasta só para guardar e restaurar o backup das suas câmeras e ajustes. Ele **não** vê, lê nem altera nenhum outro arquivo do seu Google Drive. O backup vai direto do seu celular para o seu Drive: o desenvolvedor não recebe nem guarda esses dados.

Você pode sair da conta a qualquer momento em Ajustes > Backup, e remover o acesso em https://myaccount.google.com/permissions.

## Acesso fora de casa

Para ver as câmeras pelos dados móveis, o app usa o serviço de nuvem P2P do fabricante das câmeras (Xiongmai/JFTech), com o número de série e o login da câmera, do mesmo jeito que o app oficial do fabricante.

## Vigia com IA (opcional)

- A IA offline roda **no próprio celular**: as imagens das câmeras não saem do aparelho. O modelo de IA é baixado uma vez dos servidores do Google (TensorFlow).
- Se você ligar a **IA da nuvem** (Gemini, Claude ou ChatGPT) e colocar **a sua chave de API**, a foto do momento do aviso é enviada direto do seu celular para o serviço escolhido, só para descrever a cena. O desenvolvedor não recebe essas imagens. Cada serviço segue a própria política de privacidade.

## O que o app não faz

- Não mostra anúncios.
- Não vende nem compartilha seus dados.
- Não envia suas imagens para nenhum servidor do desenvolvedor.

## Contato

Dúvidas: abra uma issue em https://github.com/odorizzioficial/OlhoVivo/issues
