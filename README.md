# Afinador Violao

Aplicativo Android simples para afinar violao pelo microfone.

## APK

O arquivo pronto para instalar fica em:

`AfinadorViolao.apk`

## Recursos

- Afinacao padrao de violao: E A D G B E.
- Ponteiro com indicacao de grave, afinado e agudo.
- Leitura rapida com janela deslizante.
- Toque em uma corda para travar o alvo.
- Correcao de harmonicos comuns do violao.

## Build

Este projeto usa somente as ferramentas do Android SDK, sem Gradle.

No PowerShell:

```powershell
powershell -ExecutionPolicy Bypass -File .\build-apk.ps1
```

O script gera `AfinadorViolao.apk` assinado para instalacao local.

## Observacao

A chave local de assinatura (`afinador-debug.keystore`) nao deve ser publicada. Ela fica fora do Git para permitir atualizacoes locais futuras sem expor a chave.
