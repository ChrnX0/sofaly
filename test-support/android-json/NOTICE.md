# org.json do Android (só testes)

Cópia de `libcore/json/src/main/java/org/json/` do AOSP, ramo `android14-release`
(JSON, JSONArray, JSONException, JSONObject, JSONStringer, JSONTokener).
Licença: Apache License 2.0, Copyright (C) 2010 The Android Open Source Project (cabeçalho de cada arquivo).

Mudança feita: removidas as importações e anotações internas do sistema (`@UnsupportedAppUsage`, `@SystemApi`,
`libcore.util.NonNull`/`Nullable`). Nenhuma linha de lógica mudou.

Uso: só `testImplementation` dos módulos `:app` e `:core`. Não entra no APK (na TV vale o org.json do próprio sistema).
