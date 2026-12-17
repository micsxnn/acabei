# Acabei — acesso de fora direto por IPv6

**Data:** 2026-12-17
**Status:** implementado na 1.4.0

## Intenção

Permitir usar o Acabei de outra rede (4G, trabalho, outra Wi-Fi) sem
depender de servidor na internet, relay ou serviço de terceiros.

## O que já existia e o que faltava

O hub já tentava UPnP para abrir uma porta IPv4, mas:

- escutava só em `0.0.0.0` (IPv4), então o IPv6 anunciado não era alcançável;
- só preenchia `remote.ipv6` quando o UPnP dava certo; sem UPnP o estado
  ficava indisponível e o QR não levava IPv6;
- o app Android descartava o IPv6 do QR no pareamento e só usava IPv6
  depois de aprender pelo estado do hub; também não priorizava o último
  caminho que conectou nem acordava na troca de rede.

## Abordagem escolhida

1. **Hub dual-stack**: quando `bind` é `0.0.0.0`, escuta em `::` com
   `ipv6Only: false` (aceita IPv4 e IPv6; fallback automático do Node se
   IPv6 não existir).
2. **IPv6 sempre no estado e no QR**: `remote.ipv6` é lido direto das
   interfaces globais, independente do UPnP; o QR de pareamento inclui
   `ipv6=` mesmo com UPnP indisponível/CGNAT. O painel atualiza o QR ao
   vivo quando o estado remoto muda.
3. **Android lembra o caminho**: `AcabeiSettings.ipv6Url` persiste o IPv6
   do pareamento/estado; a fila de candidatos (LAN → público → IPv6 do
   hub → IPv6 guardado) prioriza o último caminho ativo e joga falhas
   recentes para o fim. Um callback de rede reinicia a conexão ao trocar
   Wi-Fi/4G.
4. **UI honesta**: Configurações e painel mostram "IPv6 direto" quando é
   o caminho disponível.

## Não-objetivos

- Relay, nuvem, Tailscale, Firebase ou qualquer servidor de terceiros.
- Garantir acesso se o provedor/rede não tiver IPv6 e o roteador não
  permitir UPnP/encaminhamento IPv4 — isso é limitação física de NAT.
- TLS (continua documentado como limitação).

## Limitações

O IPv6 direto exige IPv6 global no Linux e na rede do celular, e firewall
do roteador liberando TCP 4747. Sem IPv6, o caminho IPv4 continua
dependendo de UPnP ou encaminhamento manual; CGNAT sem IPv6 não tem
caminho de fora.
