# 내장 페르소나 팩

팩 파일은 `app/src/main/assets/personas/<id>.json`, 읽는 코드는 `app/src/main/java/com/example/chatbotchichi/PersonaPack.kt` 에 있다.

## 팩 형식 (schema 1)

| 칸 | 뜻 |
|---|---|
| `id` | 팩 식별자. `^[a-z0-9-]+$` |
| `schema` | 형식 버전(현재 1) |
| `displayName` | 화면과 프롬프트에 쓰는 이름 |
| `kind` | `self`(본인 말투) 또는 `character`(캐릭터풍) |
| `oneLiner` | 한 줄 소개 |
| `personality` | 성격 요약 |
| `speechRules` | 말투 규칙 목록 |
| `examples` | `{situation, reply}` 예시. 새로 쓴 문장만 넣는다 |
| `forbidden` | 하지 말아야 할 표현·행동 |
| `sources` | `{title, url}` 출처 |
| `notice` | 팩 고지 문구 |

## 읽기 규칙

- 팩은 JSON(`schema` 1)이며 `org.json` 으로 읽고 쓴다. 새 의존성은 없다.
- `PersonaPacks.parse` 는 JSON 오류, `id` 없음/공백/`^[a-z0-9-]+$` 위반, `displayName` 없음/공백, `kind` 가 `self|character` 가 아님을 `IllegalArgumentException` 으로 거절한다. 배열 칸의 공백 항목은 버린다.
- `loadBuiltins` 는 `personas/<id>.json` 을 `BUILTIN_IDS` 순서로 읽고, 없거나 잘못된 팩만 건너뛴다.
- `toPromptBlock` 은 이름·소개, 성격, 말투 규칙, 금지, 예시 순으로 한국어 블록을 만들고, `maxChars` 를 넘지 않게 뒤 줄부터 덜어낸다. 이름은 항상 남는다.

## 내장 팩

- **허동운** (`heo-dongun`, self): 본인 카톡 말투를 집계한 특징(아주 짧게, 문장부호 거의 없음, 반말 위주, 이모지 없음, 짧은 응답어)으로 만들었다. 문장 원문과 사람 이름·장소는 들어 있지 않고, 예시는 일반 상황으로 새로 썼다.
- **노조미** (`nozomi`, character): 웃음 '파햐햐', 물결(~), 장난스럽지만 배려하는 성격.
- **히카리** (`hikari`, character): 단답, 말끝을 '-'로 늘이기, 자기를 '히카리'라고 부르기, 짧은 영어 단어, 띄어쓰기 생략 경향.

## 캐릭터 팩 고지

노조미·히카리 팩은 **비공식 팬 제작**이다. 게임 데이터·이미지·음성·대사를 포함하지 않고 말투 특징만 새로 적었다. 블루 아카이브는 NEXON Games 의 IP 이다. 출처는 팩의 `sources` 에 적었다.

## 팩에 기억·대화 기록을 넣지 않는 이유

팩은 앱에 들어 있거나 공유될 수 있는 파일이다. 대화 기록이나 기억에는 상대방의 개인정보가 섞일 수 있어, 팩에는 성격·말투 규칙·새로 쓴 예시만 둔다. 기억과 대화 기록은 기기 안의 별도 저장소(`docs/storage-and-memory.md`)에서 다룬다.
