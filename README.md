# DM TV Player

App Android TV da DM e-Bike. Toca na TV da loja os vídeos programados no
**Sistema DM e-Bike › DM TV — Central de Mídia** (dmebike.com.br/sistema).

## Como funciona
1. Ao abrir pela primeira vez, a TV mostra um **código de 6 dígitos**.
2. No sistema: **DM TV › TVs › Vincular TV**, digite o código e escolha a programação.
3. A TV baixa os vídeos (com conferência MD5), guarda na memória e toca em loop.
   Sem internet, continua tocando o que já baixou.
4. A cada 15 s a TV avisa o sistema o que está tocando e recebe os comandos do painel
   (reproduzir, pausar, retomar, reiniciar playlist, sincronizar, reiniciar app,
   orientação, trocar programação). A programação é conferida a cada 60 s.

Controle remoto: qualquer tecla mostra a situação da TV; **MENU** sincroniza;
**VOLTAR** duas vezes sai do app.

## APK
Cada envio para `main` gera o APK pelo GitHub Actions (aba **Actions** e **Releases**).
A assinatura usa a chave padrão de desenvolvimento do Android (`app/dm-tv-debug.keystore`,
senha pública `android`), sempre a mesma, para a TV aceitar as atualizações.

## Abrir sozinho ao ligar a TV
Na primeira abertura o app pede a permissão **"Sobrepor a outros apps"**. Com ela,
o Android TV deixa o app abrir sozinho quando a TV liga.
