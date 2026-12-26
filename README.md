# Cinema Disc Player

Aplicativo Android independente para reprodução e inspeção de DVDs e Blu-rays, com foco em leitores ópticos externos conectados por USB OTG.

## Dispositivo de referência
- Xiaomi 2405CRPFDL
- Android 16 (API 36)
- Arquitetura inicial: Kotlin + Android USB Host

## Estado atual
Esta é a fundação do projeto. A primeira etapa implementa a estrutura Android e a detecção de dispositivos USB. A presença de um dispositivo USB não garante que o Android exponha o leitor como unidade de bloco; leitura óptica direta exigirá implementação USB Mass Storage/SCSI-MMC e testes com hardware real.

## Escopo planejado
- Detecção e autorização de leitores USB.
- Identificação de mídia DVD e Blu-ray.
- Leitura de estruturas DVD-Video (VIDEO_TS) e Blu-ray (BDMV).
- Reprodução com motor compatível, menus, capítulos, áudio e legendas.
- Diagnósticos copiáveis.

## Limitações e conformidade
A reprodução de discos comerciais protegidos pode exigir componentes, chaves, licenças e autorizações específicas (por exemplo, AACS/BD+). O projeto não promete contornar proteções. A compatibilidade será validada por etapas com discos e leitores legítimos.

## Desenvolvimento
Abra o projeto no Android Studio e aguarde a sincronização do Gradle.