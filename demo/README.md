# Offline Spring Incognito replay

The demo uses Spring Boot auto-configuration, local PT-BR and optional English detectors, the Spring AI OpenAI client and a scripted HTTP server bound to IPv4 loopback. The server uses dummy credentials and simulates model replies with server-sent events. The HTML contains the actual decoded request bodies from this run. It makes no network calls, accepts no user input and runs no model in the browser. Elapsed times include local setup and transport and are unsuitable for provider comparisons.

## Reproduce

Provision both models once using [the ONNX guide](../ONNX.md) and cache Maven dependencies. From the project root, run the following command and open `demo/target/spring-incognito.html`.

```sh
./mvnw -o clean verify -Dincognito.ptbr.directory="$PWD/../models/pii-br" -Dincognito.en.directory="$PWD/../models/pii-en"
```

The scenario test runs only when the Portuguese model property is set. The English tab requires the English model property. It checks request counts, protected fields, the absence of original fixture values from the bodies, the empty tool argument object, the absence of tools in the second request and the local rejection. Each run produces different tokens.

| Tab | What to inspect | Requests |
| --- | --- | ---: |
| Conversation | Four turns with two people named João, an unresolved `J O A O` and a local confirmation before a tool call. Compare the third message in turns three and four. | 5 |
| English | Spelled-out name and complete US address with local English inference | 1 |
| Advisor | Registration with name, CPF and email detected locally | 1 |
| Advisor + tool | A reviewed user message, one bound lookup, a protected email in the second body and a split token in the response | 2 |
| Record + tool | Annotated input and result, a local CONTACT edge and restoration of only the authorized name after assembly | 2 |
| Local graph | Two people with the same first name, a document edge and trusted local confirmation of the ambiguous mention | 0 |
| JSON | A numeric birth date in `diaNascimento` and a phone number in `fone`. Both values are completely replaced before dispatch | 1 |
| Blocked | The spoken Portuguese birth date and phone number both receive tokens. Local review rejects the extra `observacao` field containing a synthetic passphrase | 0 |

Compare **JSON** and **Blocked**. In both examples, the field name `fone` and the number format support a `PHONE` token. The local policy requires exactly two fields in a fixed layout, with `DATE_OF_BIRTH` for the date and `PHONE` for the phone. It rejects an ambiguous `SENSITIVE` token, a `CPF` token in the phone field, leftover text or any extra field, even one containing a token. The red panel shows the rejected candidate locally. No request reaches the loopback server for that scenario.

Short labels are a display aid. Select **View request JSON** for the full tokens. Select **Replay chunks** to play the recorded text fragments at a readable speed. Advisor mapping labels come from known test fixtures. The guarded client closes a standalone user scope before provider dispatch. The conversation retains local references across turns and rechecks history. The provider sees no candidate list. The record and graph scenarios use explicit scopes and application-supplied edges. Neither the provider nor the detection model resolves identity.

The HTML intentionally contains synthetic originals and the rejected candidate for inspection. Never generate a replay using real personal data. See [TraceDemo.java](src/main/java/incognito/demo/TraceDemo.java) for the configured consumer and [LoopbackProvider.java](src/main/java/incognito/demo/LoopbackProvider.java) for the scripted replies.
