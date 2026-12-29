<h1>
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/images/banner-ko-dark.svg">
    <img src="docs/images/banner-ko-light.svg" alt="kt-la: 예상 밖의 순서까지 논리로." width="100%">
  </picture>
</h1>

[English](README.md) | 한국어

앱이 가질 수 있는 상태, 일어날 수 있는 일, 항상 참이어야 할 규칙을 Kotlin 스펙으로 적으세요. kt-la는 일이 어떤 순서로 일어나든 스펙에서 나올 수 있는 모든 상태를 방문하고, 규칙이 깨지는 가장 짧은 길을 보여 줍니다.

스펙은 평범한 Kotlin 코드이고 단위 테스트로 실행합니다.

- 코드를 쓰기 전에 설계의 빈틈을 찾습니다.
- 어떤 일이 언젠가는 끝나는지 확인합니다. 예를 들어 재시도가 영원히 이어지지 않는지 봅니다.
- 같은 스펙의 모든 단계를 실제 코드로 실행해, 둘이 처음 달라지는 단계를 찾습니다.

통과했다는 결과는 스펙에 적은 것에만 해당합니다. [통과가 증명하지 않는 것](#통과가-증명하지-않는-것)을 함께 읽어 주세요.

## 설치

```kotlin
kotlin {
    sourceSets {
        commonTest.dependencies {
            implementation("io.github.l2hyunwoo:kt-la:0.2.0")
        }
    }
}
```

Android나 JVM 모듈에서는 `testImplementation("io.github.l2hyunwoo:kt-la:0.2.0")`을 씁니다. 계측 테스트에서는 `androidTestImplementation`을 씁니다.

지원 대상은 `jvm`(Java 11 이상), `macosArm64`, `iosArm64`, `iosSimulatorArm64`입니다. Kotlin 2.3.21로 빌드했습니다. 의존성은 Kotlin 표준 라이브러리뿐입니다.

## 스펙 쓰기

예제에서는 import와 테스트 클래스를 뺐습니다. `spec`은 `io.github.l2hyunwoo.ktla` 패키지에 있습니다. `@Test` 함수는 클래스 안에 넣고, 테스트 의존성에 `kotlin("test")`를 추가하세요.

사용자가 검색창에 `c`를 치고 곧바로 `ca`를 칩니다. `c`의 응답이 마지막에 오면 화면에는 무엇이 있을까요?

상태, 일어날 수 있는 일, 규칙을 적습니다. `waiting`에는 아직 응답이 오지 않은 검색어를 담습니다.

```kotlin
data class Search(
    val typed: String? = null,
    val waiting: Set<String> = emptySet(),
    val shown: String? = null,
)

val searchSpec = spec(Search()) {
    action("type c", { typed == null }) {
        copy(typed = "c", waiting = waiting + "c")
    }
    action("type ca", { typed == "c" }) {
        copy(typed = "ca", waiting = waiting + "ca")
    }
    for (q in listOf("c", "ca")) {
        action("answer $q", { q in waiting }) {
            copy(waiting = waiting - q, shown = q)
        }
    }

    always("the last text wins") {
        waiting.isNotEmpty() || shown == typed
    }
    mayStop { waiting.isEmpty() }
}

@Test
fun searchRulesHold() {
    println(searchSpec.check())
}
```

`check()`는 모든 순서를 시도하고, 규칙이 깨지는 가장 짧은 순서를 출력합니다.

```text
RULE_BROKEN
rule: the last text wins
order:
  start: Search(typed=null, waiting=[], shown=null)
  1. type c: Search(typed=c, waiting=[c], shown=null)
  2. type ca: Search(typed=ca, waiting=[c, ca], shown=null)
  3. answer ca: Search(typed=ca, waiting=[c], shown=ca)
  4. answer c: Search(typed=ca, waiting=[], shown=c)
do: Show the order to the user. Change the actions, or ask the user whether the rule is right. Do not weaken the rule alone.

states: 8
```

4단계에서 `c`의 늦은 응답이 `ca`의 결과를 덮어썼습니다. 지금 입력된 검색어의 응답일 때만 화면을 바꾸세요.

```kotlin
copy(
    waiting = waiting - q,
    shown = if (q == typed) q else shown,
)
```

```text
PASSED: all 8 states, 9 transitions, depth 4
```

| `spec { }` 안에서 | 뜻 |
|---|---|
| `action(name, enabled, guaranteed) { next }` | `enabled`가 참인 동안 일어날 수 있는 일입니다. 블록은 다음 상태를 돌려줍니다. |
| `always(name) { }` | 모든 상태에서 참이어야 합니다. |
| `canReach(name) { }` | 적어도 한 상태에서 참이어야 합니다. 스펙이 너무 좁은 탓에 규칙이 통과하는 일을 막습니다. |
| `eventually(name, after) { }` | `after`가 참이 되면 그때나 그 뒤에 이 조건도 참이 되어야 합니다. |
| `mayStop { }` | 어떤 action도 상태를 더 바꿀 수 없어도 괜찮은 상태입니다. 그 밖의 상태에서 멈추면 실패입니다. |

## 실제 코드 확인하기

스펙은 이제 맞습니다. 앱도 맞을까요? 순수해야 하는 것은 스펙뿐입니다. 검사하는 코드는 상태를 갖거나 데이터베이스에 쓰는 것 같은 부수 효과가 있어도 됩니다. 다만 `create`가 매번 같은 상태에서 시작하게 해야 합니다.

흔히 보는 `ViewModel`입니다.

```kotlin
class SearchViewModel(
    private val scope: CoroutineScope,
    private val load: suspend (String) -> String,
) {
    var typed: String? = null
    var shown: String? = null

    fun type(text: String) {
        typed = text
        scope.launch { shown = load(text) }
    }
}
```

스펙의 action마다 코드를 연결합니다. 여기서는 테스트가 시킬 때만 응답하는 가짜 서버를 씁니다.

```kotlin
class Screen(scope: CoroutineScope) {
    private val answers = mutableMapOf<String, CompletableDeferred<String>>()
    private val model = SearchViewModel(scope) { text -> answers.getValue(text).await() }

    fun type(text: String) {
        answers[text] = CompletableDeferred()
        model.type(text)
    }

    fun answer(text: String) {
        answers.getValue(text).complete(text)
    }

    fun state() = Search(model.typed, answers.filterValues { it.isActive }.keys, model.shown)
}

@Test
fun codeFollowsSpec() = runTest {
    val result = searchSpec.checkCode(
        create = { Screen(backgroundScope) },
        observe = { it.state() },
    ) {
        for (q in listOf("c", "ca")) {
            on("type $q") { it.type(q); runCurrent() }
            on("answer $q") { it.answer(q); runCurrent() }
        }
    }
    println(result)
}
```

```text
CODE_DIFFERS
order:
  start: Search(typed=null, waiting=[], shown=null)
  1. type c: Search(typed=c, waiting=[c], shown=null)
  2. type ca: Search(typed=ca, waiting=[c, ca], shown=null)
  3. answer c: Search(typed=ca, waiting=[ca], shown=null)
code: Search(typed=ca, waiting=[ca], shown=c)
do: Show the order to the user. Fix the code, or ask the user whether the spec is wrong. Do not change the spec alone.

states: 8
```

`order:`의 마지막 줄은 스펙이 기대하는 상태이고, `code:`는 앱이 보여 주는 상태입니다. `SearchViewModel`은 앞선 요청을 취소해야 합니다.

```kotlin
private var request: Job? = null

fun type(text: String) {
    typed = text
    request?.cancel()
    request = scope.launch { shown = load(text) }
}
```

```text
PASSED: all 8 states, 9 transitions, depth 4
```

`checkCode`는 먼저 스펙을 확인합니다. 그다음 `create`로 새로 만든 객체를 전이(상태가 한 번 바뀌는 단계)마다 가장 짧은 길로 실행하며, 단계마다 `observe`의 값을 스펙의 상태와 비교합니다. 마지막으로 같은 객체로 전이를 계속 이어 갑니다. 이때 취소하지 않은 타이머처럼 앞 단계가 남긴 것 때문에 생기는 버그를 찾습니다.

- `checkCode`는 `suspend` 함수입니다. 예제의 `runTest`와 `runCurrent`는 `kotlinx-coroutines-test`에 있습니다.
- 테스트 본문에서 직접 호출하세요. `launch` 안에서 `checkCode`가 취소되면 코루틴이 그 사실을 숨겨 테스트가 통과합니다.
- `create`에서 객체를 새로 만들고, 코드가 취소하는 코루틴 스코프를 여러 실행이 공유하지 않게 하세요. 앞선 실행이 남긴 것이 다음 실행의 버그를 숨길 수 있습니다.
- 데이터베이스나 화면처럼 열어 둔 것이 있으면 `observe` 뒤에 `close = { it.close() }`를 넣어 닫으세요.
- 비동기 작업은 `on` 안에서 끝내세요. 예를 들어 `runCurrent()`를 씁니다. `on`이 끝나면 바로 상태를 비교합니다.
- `observe`는 일시 중단해도 되지만, 기다리는 동안 다른 코루틴이 실행됩니다. 마지막 중단이 끝난 뒤에 모든 값을 읽으세요. 그러지 않으면 두 순간의 값이 섞일 수 있습니다.

Android에서 `checkCode`는 JVM 테스트, Robolectric 테스트, 계측 테스트(`androidTest`)에서 쓸 수 있습니다. 0.1.0을 Robolectric과 Android 16 에뮬레이터에서 돌려 보았습니다. 한 테스트는 Room과 DataStore를, 다른 테스트는 Activity를 다시 만드는 Compose 화면을 검사했습니다. 실기기와 실제 서비스 중인 앱에서는 돌려 보지 않았습니다. 전이마다 화면을 새로 열면 에뮬레이터에서는 Robolectric보다 훨씬 오래 걸립니다. 그때는 `fewStarts = true`를 넣어 한 번 연 화면으로 계속 이어 가게 하세요.

무엇을 어디서 검사할지, 코드를 어떻게 기다릴지는 [Check real code](docs/real-code.md)(영어)에 있습니다. 타이머, 저장 도중에 죽는 앱, 데이터베이스 업데이트 예제도 있습니다.

- `runTest`는 기본으로 60초가 지나면 실패합니다. 오래 걸리는 확인에서는 `timeout`을 늘리거나 `runBlocking`을 쓰세요.

## 코드를 쓰기 전에 빈틈 찾기

서버는 결제를 처리했는데 응답이 오기 전에 연결이 끊겼습니다. 화면에는 결제 버튼이 다시 나타나고, 사용자는 그 버튼을 누릅니다.

```kotlin
data class Pay(
    val screen: String = "ready",
    val taps: Int = 0,
    val onTheWay: Int = 0,
    val charges: Int = 0,
)

val paySpec = spec(Pay()) {
    action("tap Pay", { screen == "ready" && taps < 2 }) {
        copy(screen = "waiting", taps = taps + 1, onTheWay = onTheWay + 1)
    }
    action("server charges", { onTheWay > 0 }) {
        copy(onTheWay = onTheWay - 1, charges = charges + 1)
    }
    action("answer arrives", { screen == "waiting" && onTheWay == 0 }) {
        copy(screen = "paid")
    }
    action("connection drops", { screen == "waiting" }) {
        copy(screen = "ready")
    }

    always("the user pays at most once") { charges <= 1 }
    canReach("a finished payment") { screen == "paid" }
    mayStop { screen == "paid" || taps == 2 }
}

@Test
fun payRulesHold() {
    println(paySpec.check())
}
```

`onTheWay`는 서버가 아직 처리하지 않은 요청의 수입니다. `taps < 2`는 횟수가 끝없이 늘지 않게 합니다. 두 번만 눌러도 문제가 드러납니다. `mayStop`이 `taps == 2`를 허용하는 까닭은 스펙이 거기서 끝나기 때문이지, 앱이 끝나서가 아닙니다.

```text
RULE_BROKEN
rule: the user pays at most once
order:
  start: Pay(screen=ready, taps=0, onTheWay=0, charges=0)
  1. tap Pay: Pay(screen=waiting, taps=1, onTheWay=1, charges=0)
  2. server charges: Pay(screen=waiting, taps=1, onTheWay=0, charges=1)
  3. connection drops: Pay(screen=ready, taps=1, onTheWay=0, charges=1)
  4. tap Pay: Pay(screen=waiting, taps=2, onTheWay=1, charges=1)
  5. server charges: Pay(screen=waiting, taps=2, onTheWay=0, charges=2)
do: Show the order to the user. Change the actions, or ask the user whether the rule is right. Do not weaken the rule alone.

states: 13
```

서버가 두 번째 탭을 새 결제로 받아들였습니다. 두 번 모두 같은 결제 ID를 보내고, 서버가 ID마다 한 번만 청구하게 하세요. 스펙에는 ID가 없습니다. `charges = 1`이 그 동작을 나타냅니다.

```kotlin
action("server charges", { onTheWay > 0 }) {
    copy(onTheWay = onTheWay - 1, charges = 1)
}
```

```text
PASSED: all 13 states, 16 transitions, depth 6
```

아직 코드를 쓰지 않았지만 서버가 무엇을 해야 하는지 알게 되었습니다. 스펙은 서버가 그렇게 동작한다고 가정합니다. 서버가 정말 그런지는 증명하지 않습니다.

## 끝나는지 확인하기

```kotlin
data class Retry(val phase: String = "idle", val tries: Int = 0)

val retrySpec = spec(Retry()) {
    action("send", { phase == "idle" }, guaranteed = true) { copy(phase = "sent", tries = tries + 1) }
    action("ok", { phase == "sent" }) { copy(phase = "done") }
    action("error", { phase == "sent" }, guaranteed = true) { copy(phase = if (tries >= 3) "gaveUp" else "idle") }

    eventually("a sent request ends", after = { phase == "sent" }) { phase == "done" || phase == "gaveUp" }
    mayStop { phase == "done" || phase == "gaveUp" }
}
```

`guaranteed`가 아닌 action은 영원히 일어나지 않을 수도 있습니다. `guaranteed`인 action은 계속 가능한 상태라면 언젠가 반드시 일어납니다(TLA+의 약한 공정성). `error`가 `guaranteed`가 아니면 `check`는 `MAY_NEVER_END`로 실패하고, 요청이 머무를 수 있는 상태를 보여 줍니다. 횟수 제한(`tries >= 3`)과 `tries`를 함께 지우면 같은 코드로 실패하고, 되풀이되는 단계를 보여 줍니다. 횟수 제한만 지우면 `tries`가 끝없이 늘어 `INCOMPLETE`로 실패합니다. 상태에 있는 횟수에는 모두 상한을 두세요.

## 실패

`check`와 `checkCode`는 `AssertionError`의 하위 타입인 `SpecError`를 던집니다. 메시지에는 찾은 문제가 모두 들어 있습니다. 각 문제는 아래 코드 가운데 하나로 시작하고, 다음에 할 일(`do:`)로 끝납니다. 코딩 에이전트가 읽을 수도 있으므로, 거기서 "the user"는 앱이 무엇을 해야 하는지 정하는 사람입니다.

| 코드 | 뜻 |
|---|---|
| `RULE_BROKEN` | 어떤 상태가 `always` 규칙을 깹니다. |
| `STUCK` | 어떤 action도 상태를 더 바꿀 수 없는데 `mayStop`이 허용하지 않습니다. |
| `NOT_REACHED` | `canReach`의 조건이나 `eventually`의 `after`를 만족하는 상태가 없습니다. |
| `NEVER_HAPPENS` | 어떤 상태에서도 일어날 수 없는 action이 있습니다. |
| `MAY_NEVER_END` | `eventually`가 끝내 참이 되지 않을 수 있습니다. |
| `NOT_REPEATABLE` | 같은 상태에서 다른 결과가 나오거나, 블록이 상태 객체를 직접 수정합니다. |
| `THREW` | 스펙의 블록이 예외를 던졌습니다. |
| `INCOMPLETE` | 상태가 `maxStates`보다 많습니다. 아무것도 증명되지 않았습니다. |
| `BAD_SPEC` | 이름이 비었거나 겹치거나 빠졌습니다. 또는 `checkCode`가 초기 상태를 둘 이상 받았습니다. |
| `CODE_DIFFERS` | 코드가 스펙과 다른 상태를 보여 주거나 예외를 던졌습니다. |

## 통과가 증명하지 않는 것

- **적은 것만 확인합니다.** 스펙에 없는 일은 통과해도 알 수 없습니다. 항목이 스펙보다 많은 경우도 마찬가지입니다. `checkCode`도 스펙이 허용하는 것만 시도합니다. 두 번째 탭처럼 코드가 거절해야 하는 일을 확인하려면, 상태를 그대로 두는 action을 추가하세요.
- **상태는 불변이고 값으로 비교되어야 합니다.** 모든 값을 생성자에 둔 `data class`와 `sealed` 타입을 쓰세요. `equals`가 무시하는 차이가 있으면 그 뒤의 상태는 확인하지 않습니다.
- **`Set`과 `Map`의 순서에 따라 결과가 달라지면 안 됩니다.** kt-la는 같은 상태의 다른 순서를 100,000개까지 비교합니다. 그보다 많으면 문제를 놓칠 수 있습니다. 출력한 결과에 그 사실이 나오므로 결과를 항상 출력하세요.
- **`guaranteed`는 여러분의 가정입니다.** 서버가 정말 응답하는지는 확인하지 않습니다.
- **`checkCode`는 끝까지 실행되지 않거나 실행끼리 영향을 주면 틀린 코드를 통과시킬 수 있습니다.** `launch`는 취소된 사실을 숨길 수 있으므로 테스트 본문에서 직접 호출하세요. `create`에서 객체를 새로 만들고, 코드가 취소하는 코루틴 스코프를 여러 실행이 공유하지 않게 하세요.

[모든 한계(영어)](docs/limits.md)에는 상태 객체를 직접 수정하는 경우, 시간과 난수, `checkCode`가 보지 못하는 것도 있습니다.

## 코딩 에이전트와 함께 쓰기

[`skills/kt-la/SKILL.md`](skills/kt-la/SKILL.md)는 코딩 에이전트에게 요구사항을 스펙으로 옮기는 법, 요구사항이 정하지 않은 경우를 사람에게 묻는 법, 통과시키려고 규칙을 약하게 바꾸지 않는 법을 알려 줍니다. `skills/kt-la` 폴더를 `.claude/skills` 같은 프로젝트의 스킬 폴더에 복사하세요.

## TLA+와의 관계

kt-la의 목적은 [TLA+](https://lamport.azurewebsites.net/tla/tla.html)와 같습니다. 다만 TLA+ 문법을 쓰지 않습니다. 스펙은 평범한 Kotlin 코드이고 단위 테스트로 실행합니다. kt-la는 별개의 프로젝트이며 TLA+ 프로젝트의 공식 도구가 아닙니다.

**kt-la-plus**는 이미 있는 TLA+ 스펙으로 Kotlin 코드를 검사합니다. TLA+ 파일을 직접 읽지 않고, TLA+의 모델 검사기 TLC가 그 스펙으로 만든 상태 그래프를 읽습니다. JVM에서만 쓰는 별도 모듈이고, 이름의 "plus"는 TLA+의 플러스입니다: `testImplementation("io.github.l2hyunwoo:kt-la-plus:0.2.0")`. 쓰는 방법은 [Check Kotlin code against a TLA+ spec](docs/tla.md)(영어)에 있습니다.

## 라이선스

[Apache License 2.0](LICENSE)
