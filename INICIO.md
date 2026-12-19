# Incognito for Spring Boot em 5 minutos

Com o starter `incognito-spring-boot-starter`, transforme `Envie para demo@example.org.` em `Envie para <EMAIL:…>.` na própria JVM, sem modelo de IA nem credenciais. Aqui, o identificador do token está abreviado.

Se a aplicação usa Quarkus, siga o [guia da extensão CDI](QUARKUS.md). O comando `sh examples/verify-quarkus.sh` testa a extensão em uma aplicação independente.

## Teste o exemplo pronto

Na raiz do repositório, use JDK 21 ou 25 e um terminal Unix com `curl`, `unzip` e `sha256sum` ou `shasum`. O primeiro download pode levar mais tempo.

```sh
./mvnw -pl starter -am clean package
sh examples/verify.sh local
```

Confira o `BUILD SUCCESS` nos dois comandos. Os [testes](examples/local/src/test/java/example/LocalProtectionTest.java) iniciam o Spring Boot sem Spring AI e verificam a substituição de um e-mail e dos códigos de crachá e lote. O script usa um repositório Maven isolado em `examples/target/repository`.

## Use na sua aplicação

O starter lê as chaves `incognito.*`. No YAML, deixe `incognito:` na raiz. Se você usou um snapshot anterior, remova o prefixo `spring.` das chaves da biblioteca, inclusive nos perfis ativos. Por exemplo, a variável de ambiente do advisor agora é `INCOGNITO_ADVISOR_ENABLED`. O starter recusa as chaves antigas em arquivos de configuração e variáveis de ambiente ao iniciar.

O snapshot de desenvolvimento ainda não está publicado. Para usá-lo em outro projeto Maven, instale os artefatos locais com `./mvnw -pl starter -am install` **na raiz da biblioteca**. Inclua a dependência no `pom.xml` da aplicação.

```xml
<dependency>
    <groupId>dev.incognito</groupId>
    <artifactId>incognito-spring-boot-starter</artifactId>
    <version>0.1.0-SNAPSHOT</version>
</dependency>
```

Para usar o starter sem as dependências do Spring AI, copie as [exclusões do exemplo local](examples/local/pom.xml).

Em `src/main/resources`, escolha **um** dos arquivos abaixo para ativar o bean `Pseudonymizer`.

**application.properties**

```properties
incognito.pseudonymization.enabled=true
incognito.profile=performance
```

**application.yml** (requer SnakeYAML)

```yaml
incognito:
  pseudonymization:
    enabled: true
  profile: performance
```

Crie `PreviaLocal.java` no pacote da sua classe `@SpringBootApplication`. Cole o trecho após a declaração de pacote. O Spring injeta o pseudonimizador pelo construtor.

```java
import incognito.Scope;
import incognito.boot.Pseudonymizer;
import org.springframework.stereotype.Service;

@Service
public class PreviaLocal {
    private final Pseudonymizer pseudonymizer;

    public PreviaLocal(Pseudonymizer pseudonymizer) {
        this.pseudonymizer = pseudonymizer;
    }

    public String preparar(String mensagem) {
        try (var scope = new Scope()) {
            return pseudonymizer.protect(scope, mensagem).text();
        }
    }
}
```

Abra um `Scope` por requisição. O `try` descarta os vínculos entre tokens e originais ao sair do método. Restaure apenas valores autorizados, enquanto o escopo estiver aberto.

## Confira o resultado

Com `spring-boot-starter-test`, crie `PreviaLocalTest.java` em `src/test/java`, no mesmo pacote. Verifique o formato do token porque o identificador muda a cada chamada.

```java
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
class PreviaLocalTest {
    @Autowired PreviaLocal previa;

    @Test
    void substituiEmail() {
        String texto = previa.preparar("Envie para demo@example.org.");
        assertTrue(texto.matches("Envie para <EMAIL:[0-9a-f]{32}>[.]"));
    }
}
```

Na raiz da aplicação, execute `./mvnw -Dtest=PreviaLocalTest test`.

**Revise o texto inteiro antes de compartilhá-lo.** O perfil `performance` usa regras e pode deixar nomes em claro. Se nenhuma regra corresponder, a entrada volta intacta. Pseudonimização não garante anonimato. Mantenha entradas, resultados e tokens fora dos logs.

## Adicione um modelo local

Inclua `dev.incognito:incognito-onnx:0.1.0-SNAPSHOT` na aplicação e consulte os [termos dos modelos](THIRD-PARTY.md). Para baixar só o modelo em português na primeira inicialização, substitua a configuração anterior por esta.

```properties
incognito.pseudonymization.enabled=true
incognito.profile=balanced
incognito.onnx.enabled=true
incognito.onnx.download-mode=auto
```

Para inglês, acrescente `incognito.onnx.model=pii-distilbert-en`. Cada aplicação carrega um modelo por configuração. Para usar os dois juntos, veja o [exemplo com dois detectores](STARTER.md#both-local-models).

Para iniciar sem acesso à rede, execute `./setup-models` na raiz da biblioteca antes do deploy e remova a linha `download-mode=auto`. O comando verifica e instala os dois modelos em `~/.cache/incognito/models/`. Se a aplicação rodar com outro usuário, dê a ele permissão para acessar a pasta e ler os arquivos. Monte a pasta do idioma e defina `incognito.onnx.directory` com o caminho exato. O modo padrão é `offline`.

Para um modelo próprio, registre um [`ModelProvider`](STARTER.md#select-a-named-model) e use `incognito.model.provider` e `incognito.model.name` no lugar das propriedades de ONNX. O [exemplo em Quarkus](QUARKUS.md#select-a-named-model) usa a mesma interface e o prefixo `quarkus.incognito`.

[Regras personalizadas](STARTER.md#configure-rules) · [Anotações `@ProtectedPrompt` e `@Sensitive`](USAGE.md#structured-spring-ai-calls) · [Revisão de mensagens no Spring AI](ADVISOR.md) · [Kotlin](examples/kotlin/README.md)
