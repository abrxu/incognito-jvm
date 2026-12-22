# Offline Incognito JVM replay

The demo sends synthetic messages through a Spring Boot application to a scripted HTTP server on `127.0.0.1`. The Spring AI OpenAI client uses dummy credentials. The server streams scripted replies with server-sent events. The HTML contains the actual decoded request bodies from this run. It makes no network calls, accepts no user input and runs no model in the browser. Elapsed times include local setup and transport and are unsuitable for provider comparisons.

## Try Spanish without a model

With Maven dependencies cached, run this command from the project root and open `demo/target/incognito-es.html`.

```sh
./mvnw -o -pl demo -am -Dtest=TraceDemoTests -Dsurefire.failIfNoSpecifiedTests=false test
```

Compare **Original input** with **Received by loopback server**. The local input contains the invented name Luz Niebla, a synthetic DNI and an example email. Select **View request JSON** to see the full `PERSON`, `DOCUMENT` and `EMAIL` tokens captured in the single user message. The reply repeats only the person token, split across chunks.

This scenario enables [Spanish rules](../SPANISH.md) with `incognito.spanish.enabled=true` in a separate Spring context. The Spanish rules detect the name and DNI. The Performance profile detects the email. Local review requires the exact sentence with all three expected token types. This checks one message format and makes no claim about arbitrary Spanish text.

## Reproduce the full replay

Provision local PT-BR and optional English models using [the ONNX guide](../ONNX.md) and cache Maven dependencies. From the project root, run the following command and open `demo/target/incognito-jvm.html`.

```sh
./mvnw -o clean verify -Dincognito.ptbr.directory="$PWD/../models/pii-br" -Dincognito.en.directory="$PWD/../models/pii-en"
```

The full replay test runs only when the Portuguese model property is set. Omit the English property to skip that tab. The test checks request counts, protected fields, the absence of original fixture values from the bodies, the empty tool argument object, the absence of tools in the second request and the local rejection. Each run produces different tokens.

| Tab | What to inspect | Requests |
| --- | --- | ---: |
| Conversation | Four turns with two people named João, an unresolved `J O A O` and a local confirmation before a tool call. Compare the third message in turns three and four. | 5 |
| Advisor | Registration with name, CPF and email detected locally | 1 |
| Advisor + tool | A reviewed user message, one bound lookup, a protected email in the second body and a split token in the response | 2 |
| Record + tool | Annotated input and result, a local CONTACT edge and restoration of only the authorized name after assembly | 2 |
| Local graph | Two people with the same first name, a document edge and trusted local confirmation of the ambiguous mention | 0 |
| JSON | A numeric birth date in `diaNascimento` and a phone number in `fone`. Both values are completely replaced before dispatch | 1 |
| Blocked | The spoken Portuguese birth date and phone number both receive tokens. Local review rejects the extra `observacao` field containing a synthetic passphrase | 0 |
| Spanish | A name, DNI and email protected by local rules, with the person token echoed in Spanish | 1 |
| English | Spelled-out name and complete US address with local English inference | 1 |

Use the left and right arrow keys to switch scenarios or conversation turns while their buttons have focus. Home and End select the first and last buttons in the group.

Compare **JSON** and **Blocked**. In both examples, the field name `fone` and the number format support a `PHONE` token. The local policy requires exactly two fields in a fixed layout, with `DATE_OF_BIRTH` for the date and `PHONE` for the phone. It rejects an ambiguous `SENSITIVE` token, a `CPF` token in the phone field, leftover text or any extra field, even one containing a token. The red panel shows the rejected candidate locally. No request reaches the loopback server for that scenario.

Short labels are a display aid. Select **View request JSON** for the full tokens. Select **Replay chunks** to play the recorded text fragments at a readable speed. Advisor mapping labels come from known test fixtures. The guarded client closes a standalone user scope before provider dispatch. The conversation retains local references across turns and rechecks history. The provider sees no candidate list. The record and graph scenarios use explicit scopes and application-supplied edges. Neither the provider nor the detection model resolves identity.

Both HTML files contain synthetic originals for inspection. The full replay also includes the rejected candidate. Never generate a replay using real personal data. See [TraceDemo.java](src/main/java/incognito/demo/TraceDemo.java) for the configured consumer and [LoopbackProvider.java](src/main/java/incognito/demo/LoopbackProvider.java) for the scripted replies.
