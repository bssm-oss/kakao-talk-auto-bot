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

## 적용 순서

- 화면 위치: 전역 기본은 응답 설정 화면의 `기본 페르소나`, 방별은 방 메모리 편집 화면의 `이 방 페르소나` 스피너(`PersonaChoices`)에서 고른다.
- 어떤 팩을 쓸지: 방 설정의 `personaId` > 전역 `defaultPersonaId` > 없음. 방 `personaId` 가 `none` 이면 전역 기본이 있어도 팩을 쓰지 않는다. 없는 id 는 팩 없음으로 본다.
- 팩이 있으면 프롬프트 페르소나 문구는 `사용자 이름` 줄 + 팩 블록(예시 최대 2개) + `말투 지침` 줄이며 전체 360자(`PersonaResolver.PERSONA_TEXT_LIMIT`) 이하다. 자동 페르소나 힌트와 전역 기본 페르소나 문구는 넣지 않는다. 팩이 없으면 기존 문구 그대로다.
- 예시: 사용자가 직접 적은 예시(`personaExamples`)가 있으면 그것이 팩 예시보다 우선하고, 비어 있을 때만 팩 예시를 쓴다.
- 방별 설정이 있는 방도 같은 방식으로 전역 이름·페르소나·팩을 쓴다.

## 내장 팩

- **허동운** (`heo-dongun`, self): 본인 카톡 말투를 집계한 특징(아주 짧게, 문장부호 거의 없음, 반말 위주, 이모지 없음, 짧은 응답어)으로 만들었다. 문장 원문과 사람 이름·장소는 들어 있지 않고, 예시는 일반 상황으로 새로 썼다.
- **노조미** (`nozomi`, character): 웃음 '파햐햐', 물결(~), 장난스럽지만 배려하는 성격.
- **히카리** (`hikari`, character): 단답, 말끝을 '-'로 늘이기, 자기를 '히카리'라고 부르기, 짧은 영어 단어, 띄어쓰기 생략 경향.

## 캐릭터 팩 고지

노조미·히카리 팩은 **비공식 팬 제작**이다. 게임 데이터·이미지·음성·대사를 포함하지 않고 말투 특징만 새로 적었다. 블루 아카이브는 NEXON Games 의 IP 이다. 출처는 팩의 `sources` 에 적었다.

## 팩에 기억·대화 기록을 넣지 않는 이유

팩은 앱에 들어 있거나 공유될 수 있는 파일이다. 대화 기록이나 기억에는 상대방의 개인정보가 섞일 수 있어, 팩에는 성격·말투 규칙·새로 쓴 예시만 둔다. 기억과 대화 기록은 기기 안의 별도 저장소(`docs/storage-and-memory.md`)에서 다룬다.

## 허동운 팩을 다시 만드는 법

원문 대화는 저장소에 넣지 않는다. 순서는 다음과 같다.

1. 카카오톡에서 대화 내보내기(CSV)로 방별 파일을 받는다. 파일 이름은 `*.kakao.csv` 로 두면 `.gitignore` 가 막아 준다.
2. 스크립트로 숫자만 집계한다. 방 이름·발화자 이름·원문은 결과에 들어가지 않는다.
   `python3 scripts/extract_self_style.py --csv a.kakao.csv --csv b.kakao.csv --me 허동운 --out out/style.json`
   (`out/` 도 `.gitignore` 대상이다. 흔한 토큰은 서로 다른 방 `--min-rooms`개 이상, 합계 `--min-count`회 이상일 때만 나온다.)
3. 사람이 집계 숫자를 보고 말투 규칙과 예시를 새로 쓴다. 대화에서 문장을 복사하지 않는다.
4. 검사를 통과시킨다.
   `python3 scripts/extract_self_style.py --check 팩.json --csv a.kakao.csv --me 허동운`
   - R2: 대화 원문과 연속 6글자(공백 제외) 이상 겹침
   - R3: 다른 발화자 이름 포함
   - R4: 전화번호·이메일·숫자 10자리 이상 포함
5. 통과하면 팩만 커밋한다. CSV 와 `out/` 는 커밋하지 않는다.
