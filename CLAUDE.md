# CLAUDE.md — Sword Forge

Sword Forge는 검을 확률로 강화하는 세로형 모바일 게임이다. 이 저장소는 **Spring Boot 서버**이고, 클라이언트는 Godot에서 **Unity 6 LTS로 새로 만드는 중**이다.
대화와 문서는 한국어로 쓴다. 코드, 식별자, 커밋 메시지는 영어로 쓴다.

## 먼저 읽을 것

| 문서 | 내용 |
| --- | --- |
| `.docs/unity-transition/README.md` | 전환 요약: 결정 표, 서버 작업 순서, 유니티 주의점, 형태 등급·도감, 그림 규칙 |
| `.docs/unity-transition/plan/00_전환_기획서.md` | 전체 기획 (결정 요약, 서버 작업 목록, 유니티 점검, 로드맵, 리스크) |
| `.docs/unity-transition/plan/01~06_*.md` | 세계관·아트, 검 81종, 주문서·재료·옵션, 레이드·사냥터, 대장간·미니게임, UI |
| `.docs/unity-transition/plan/08_화면_대응.md` | 폰·폴드·태블릿 화면 대응, 넓은 배경 규격 384×480 |
| `.docs/unity-transition/plan/07_검_인스턴스_API.md` | 계열 ID + 검 인스턴스 설계 (서버 다음 작업 2·3) |
| `.docs/unity-transition/SERVER_CHANGES.md` | 전환 작업 중 이미 고친 서버 변경과 검증 결과 |
| `.docs/API_SPEC.md`, `.docs/SYSTEM_RULES.md`, `.docs/ECONOMY_DESIGN.md` | 기존 API·규칙·경제 문서 |
| `.docs/unity-transition/art/` | 게임 그림 전부(PNG): 유니티에 그대로 복사하는 `Assets/`(Resources/Art, Resources/Swords, Resources/Data JSON, Editor·Scripts C#, Fonts/Galmuri), 목록 `ASSET_LIST.md`, 움직임 규칙 `ANIMATION.md`, 검토 시트·화면 시안 `sheets/`, 생성 코드 `tools/` |

`plan/` 문서가 기획의 기준이다. 기획을 바꾸면 같은 작업에서 해당 문서도 고친다.

문서는 모두 `.docs/`에 둔다. `.docs/`는 `.gitignore`에 있어서 git에 올라가지 않는다 (로컬 전용). 새 문서도 `docs/`가 아니라 `.docs/`에 만든다.

## 규칙

- **커밋·푸시·PR은 사용자가 요청할 때만 한다.** 작업이 끝나면 무엇을 바꿨는지 알려주고 기다린다.
- **서버가 모든 규칙과 수치를 정한다.** 확률, 비용, 보상, 시간, 피해량은 서버에서 계산한다. 클라이언트 값은 믿지 않는다. 클라이언트에 게임 규칙을 복사하지 않는다 (Godot 쪽 버그 대부분의 원인이었다).
- **게임 데이터 수치**(`src/main/resources/data/*.json`)를 바꾸면 `scripts/validate_data_schemas.py`와 `scripts/simulate_balance.py`를 돌리고 결과를 남긴다. 수치는 아직 전부 초안이다.
- **검 ID 규칙:** `{계열}_{등급}_{단계}` (`jade_normal_01`, `ember_rare_06`, `thunder_legendary_04`), 81종. 밸런스 표는 계열 없는 자리 ID(`normal_01`)로 찾는다(`WeaponIds.slotOf`). 계열 없는 옛 ID는 입력으로만 받고 흑옥으로 읽는다.
- **검은 인스턴스다.** 검을 가리키는 요청은 `instanceId`. 장착·잠금·기본검은 판매·분해·재료 사용 불가. 세이브를 고칠 때는 `PlayerSaveData`의 `with*`와 `WeaponStorageService`를 쓰고, 옛 형식 생성자(개수 맵)는 관리자·테스트용으로만 쓴다(인스턴스 정보가 사라진다).
- **형태:** `base`(평범) · `refined`(정련) · `grand`(명품) · `relic`(유물). 일반은 base/refined, 레어는 + grand, 에픽·레전더리는 + relic. 형태는 단계 강화 확률에 영향을 주지 않는다 (유물형 파괴 -2%p만 예외).
- **API 응답**은 항상 `{ success, data, message }`. 오류도 `ApiResponse.fail`로 맞춘다. 없는 주소 404, CSRF 실패 403, 잘못된 요청 400.
- 보안 설정(Basic Auth, CSRF)을 끄거나 우회하는 변경은 하지 않는다. 플레이어는 `POST /api/v1/auth/guest`로 받은 Bearer 토큰, 관리자·개발은 Basic Auth를 쓰고, 둘 다 CSRF를 유지한다(2026-12-11 결정). 테스트는 test 프로필로 한다.
- 새 기능에는 통합 테스트를 같이 쓴다 (`src/test/java/com/swordforge/`).

## 명령

```bash
./gradlew test                                   # 서버 테스트 (변경 후 항상)
SPRING_PROFILES_ACTIVE=local ./gradlew bootRun   # 서버 실행 (local = H2 파일 DB, 기본 프로필은 PostgreSQL)
scripts/local_server_start.sh                    # 백그라운드 실행, .env 읽음, 기본 H2 (local_user / local_password)
scripts/local_server_stop.sh
python3 scripts/validate_data_schemas.py         # 게임 데이터 스키마·참조 검사
python3 scripts/simulate_balance.py --runs 300 --max-attempts 1000
python3 scripts/smoke_api.py                     # 실행 중인 서버에 API 스모크 테스트
docker build -t sword-forge-server .               # 운영 이미지 (배포: .docs/DEPLOY.md, deploy/compose.prod.yml)
```

Swagger: `http://localhost:8080/swagger-ui.html`. 보안이 켜진 상태의 변경 요청은 `GET /api/v1/security/csrf`로 토큰을 받아 헤더와 쿠키로 보낸다.

## 지금 상태 (2026-11-27)

- 2026-11-27 `dev`에 커밋·푸시함: 404/403 수정, 진화 재료 순서·잠금 제외, 레어→에픽 지정 검, 강화 보조 재료(`supportWeapons`), 분해 API. 내용은 `SERVER_CHANGES.md`. `./gradlew test` 64개 전부 통과(2026-11-27, `TransitionServerChangesTests` 포함).
- 픽셀 그림(PNG 885장): 검 240, 아이콘, UI, 적 24종(동작 클립), 보스 8종(부품 리그 10개), 봉인석(1지역), 배경, 시설, 이펙트, 앱 아이콘·스플래시. 그림은 모두 새 그림체로 완료(봉인석 8지역, 디테일 배경 8지역+대장간·미니게임 3, 시설 12). 봉인터(홈) 큰 검: `Resources/Art/HeroSwords/`(240장, 각도별 포즈 9프레임) + `HeroSword.cs`/`HeroSwordGlint.shader`, 규칙 `art/ANIMATION.md` ‘메인 화면 큰 검’. 시간대 배경: `Backgrounds/Regions/{지역}_{dusk|night|dawn}.png`. 미니게임 4종(검기 베기·받아치기·검 던지기·봉인석 쌓기): 기획 `plan/09_미니게임.md`, 그림 `Resources/Art/Minigames/`, 데이터 `Resources/Data/minigames.json`, 시안 `sheets/screen_mg_*.png`·`mg_*.gif`. 검별 이펙트: 81자루 × 베기·타격·치명타·새 검 공개(+영웅·전설 오라), `SwordEffects.Play(swordId, clip, pos)`, 데이터 `Resources/Data/sword_effects.json`, 규칙 `art/ANIMATION.md`. 소리: 효과음 97개(WAV, 검 계열·등급별 36개, 미니게임 31개 포함)와 임시 배경음 4곡(OGG)이 `Assets/Resources/Audio/`에 있고, 재생은 `SoundBank.Play("sfx_hammer")` / `SoundBank.Music("bgm_battle")`. 목록: `.docs/unity-transition/art/AUDIO.md`. 목록: `.docs/unity-transition/art/ASSET_LIST.md`
- 화면 시안(1080×2340): `.docs/unity-transition/art/sheets/screen_*.png` (홈, 레이드 3, 강화 3, 대장간, 보관함 4, 상점 3, 팝업 6). 배치 기준: 배경·캐릭터 180×390 ×6, UI 360×780 ×3, 글꼴 갈무리
- 움직임 규칙: `.docs/unity-transition/art/ANIMATION.md`. 작은 적은 프레임(`EnemyAnimator`), 보스는 부품 컷아웃(`BossPuppet` + rig JSON), 검은 코드 트윈, 배경은 겹 레이어(`ParallaxLayer`). 적 24종·보스 8종 모두 새 그림체로 완료
- Unity 프로젝트: `~/Documents/sword-forge-unity` (Unity 6000.3.29f1 LTS, Universal 2D, 비공개 저장소 `github.com/kjungit/sword-forge-unity`). `ApiClient`로 세이브 불러오기·강화 1회를 실제 서버와 확인함(2026-11-27, 씬 `Assets/Scenes/EnhanceProbe.unity`).
- 이 맥에서는 8080·8081을 다른 프로젝트가 쓴다. 유니티 개발용 서버는 8082 + 별도 H2(`.local/sword_forge_unity_dev`)로 띄운다 (`.env`의 `SERVER_PORT`가 스크립트 인자를 덮어씀). 실행 중인 jar를 `bootJar`가 덮어쓰면 서버가 깨지므로 `.local/sword-forge-unity-dev.jar` 복사본으로 실행한다.

## 다음 작업 순서

서버 (자세한 목록은 `plan/00_전환_기획서.md`의 서버 작업 목록):

1. ~~골드 경제 재조정~~ (2026-12-11, `economy.json`: 한 계열 전설 4까지 평균 약 8일, 08 문서)
2. ~~검 ID에 계열 추가 + 81종 데이터, 기존 세이브 마이그레이션~~ (2026-11-27)
3. ~~검 인스턴스, 한 자루마다 형태 저장~~ (2026-11-27, 형태 뽑기는 6단계에서)
4. ~~계열 해금, 새 아이템 13종~~ (2026-12-08, 상점 가격 초안 2026-12-09)
5. 옵션(2026-12-09~10) → 형태 등급·도감(2026-12-10) → 레이드(2026-12-10) → 사냥터·오프라인 8시간(2026-12-10) → 대장간 시설(2026-12-11) → 미션·출석(2026-12-11) → 도감 교환 할인·보관함 칸, 무명 페이즈별 검 편성(2026-12-23)
6. 출시 전: ~~게스트 로그인·토큰, 요청 제한, 배포 준비~~ (2026-12-11, `.docs/DEPLOY.md`). 남은 것: 구글·애플 로그인(클라이언트 ID 필요), 호스팅·실제 배포·백업

Unity (새 저장소에서):

1. Unity 6 LTS 2D 프로젝트, MCP for Unity 연결, `.docs/unity-transition/art/Assets` 복사 (2D Sprite 패키지 필요)
2. `ApiClient` (Newtonsoft Json, CSRF 헤더+쿠키, 401·403 재시도), 서버와 강화 루프 연결
3. 강화 화면과 보관함 → 나머지 화면 → 미니게임 3종(망치질·담금질·룬 각인)

## 유니티 쪽 주의 (요약)

- 딕셔너리 응답이 많다 → `com.unity.nuget.newtonsoft-json`.
- 폰에서 `127.0.0.1`은 폰 자신이다. 개발 중에는 맥의 내부 IP(안드로이드 에뮬레이터는 `10.0.2.2`)와 'Allow downloads over HTTP'.
- `Screen.safeArea`로 노치를 피한다. UI 기준 1080×2340, 넓은 화면(폴드 펼침·태블릿)은 가운데 열.
- 검 그림: `SwordSprites.Get("jade_rare_04", "grand")`. 그 밖: `GameArt.Material("abyss_trace")`, `GameArt.Enemy("dust_wraith")[GameArt.EnemyHit]`, `GameArt.Region(3)`.
- 모든 그림 PPU 16, Point 필터. Pixel Perfect Camera는 Assets PPU 16, 기준 180×390(1080×2340에서 ×6). 정수 배율로만 키운다. 기기별 대응은 `plan/08_화면_대응.md`. 임포트 설정·프레임 자르기·9-slice는 `PixelArtImporter.cs`가 한다.
- 시간(방치 보상, 입장 횟수)은 서버 기준. 레이드 피해량은 서버가 계산하고 클라이언트는 연출만 한다.
