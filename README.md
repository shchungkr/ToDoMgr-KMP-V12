# ToDoMgr — Desktop (KMP)  v4.1

할 일 · 체크리스트 · D-Day · 메모 관리 앱 (macOS / Windows)  
Kotlin Multiplatform + Compose Desktop + SQLDelight

---

## 기능 요약

### 항목 관리
- 할 일 / 체크리스트 (하위항목 포함) / D-Day / 메모 생성·편집·삭제
- 카테고리, 마감일/시간, 시작날짜, 반복 설정 (할일·체크리스트)
- D-Day: 마감날짜 + 카테고리 지정
- 메모: 본문 입력, 카테고리, 파일 첨부, 조회/편집 모드 분리 (읽기 모드에서 텍스트 선택/복사 가능)
- 메모 전체복사: 헤더 복사 버튼(📋)으로 본문 전체를 클립보드에 복사
- 이미지 첨부파일: 본문 아래 2열 갤러리로 표시 (클릭 시 확대 팝업), 일반 파일은 별도 목록
- 이미지 썸네일 하단에 파일명 표시 (반투명 오버레이)
- 체크리스트 하위항목에 15자 이내 짧은 메모 부여 (expand 조회화면에서 항목 옆 탭하여 인라인 입력/수정)
- 항목 선택 (멀티) → 복사 / 일괄 삭제
- 편집 저장 시 완료여부 유지 (수정해도 완료 상태 보존)

### 필터 & 정렬
- 메뉴: 오늘 / 전체 / 미완료 / 완료 / 카테고리별 / 미지정 / 메모
- 캘린더에서 날짜 클릭 → 해당일 마감·시작 목록 필터, 해제 시 캘린더로 복귀
- 기본보기 설정: 전월1일~익월말 / 전체 (전체·미완료·완료·카테고리·미지정 메뉴 적용)
- 정렬: 유형+마감↑ / 유형+마감↓ / 마감↓ / 마감↑ / 시작↑ / 완료↓ / 카테고리 / 제목
- 오늘 메뉴 기본 정렬: 유형+마감↑
- 전체/카테고리/미지정 기본 정렬: 유형+마감↓
- 완료숨김 ON 시 (오늘 메뉴 제외): 유형+마감↑ 자동 전환, OFF 시 유형+마감↓ 복귀
- 메뉴 이동 시 완료숨김 상태에 따라 정렬 자동 적용
- 완료숨김 토글: 전체·카테고리별·미지정·오늘 메뉴, 재시작 후에도 상태 유지
- 완료 메뉴/캘린더 날짜 필터 중: 완료숨김 미적용

### 마감일 칩 표시
- 과거: `지남` / 오늘: `오늘` / 이번 주(+2~+6일): `월요일`~`일요일` (한글) / 그 외: `M/d`
- 알림 시간 있으면 24시간제 괄호 형식: `오늘(10:00)`, `화요일(14:00)`, `지남(18:00)`
- 시작~마감 범위 항목: `+경과일/-잔여일` 표시, 완료 시 `기간종료`
- D-0 (오늘이 마감): 미완료로 분류
- 바텀패널 마감 날짜 옆에 시간 표시

### 오늘 메뉴
- 5섹션: 오늘 / 금주 / 차주 / 이후 3주 / 최근 1주간 지연
- 조기완료 항목: 완료 당일만 표시, 마감일 당일에도 조기완료 시 숨김
- `유형+마감↑` 정렬 시 오늘 메뉴 전 섹션에서 D-Day 먼저, 할일+체크리스트 통합 날짜순
- 오늘 날짜 + 마감시각이 지난 항목: 오늘 섹션 상단 빨간색, 지연 섹션에서 제외

### Lock (잠금)
- 롱클릭 → 선택 후 상단 툴바 🔒잠금 / 🔓잠금해제 버튼
- 잠긴 항목: 편집·삭제 버튼 비활성화(흐리게), 완료 체크는 허용
- 목록에 🔒 아이콘 표시 (할일·체크리스트·D-Day·메모 모두)
- Dropbox 동기화 포함 (`isLocked` 필드)

### Top 고정
- 할일·체크리스트 1건을 항상 최상단에 고정 (Dropbox 동기화)

### 파일 첨부
- 할일·체크리스트·메모에 파일 첨부
- 파일 선택 다이얼로그(`JFileChooser`) + 드래그앤드롭 동시 지원
- 드롭존 UI: 파일을 드래그하면 강조 표시, 놓으면 자동 첨부
- 원본 파일명 보존, Dropbox 업로드, lazy 다운로드
- 롱클릭으로 선택, 전체선택 버튼, 1개=개별 저장 / 2개↑=ZIP 압축 저장
- 이미지 파일은 갤러리로 표시 (클릭 시 확대 팝업, 썸네일 + 파일명 오버레이)
- 편집 패널에서 갤러리 표시, 목록 조회/체크리스트 expand에서는 파일 목록으로 표시

### 중복 실행 방지
- 앱 데이터 디렉토리에 파일 락(`.instance.lock`)을 생성해 이중 실행 차단
- 이미 실행 중이면 "이미 실행 중입니다" 안내창 표시 후 즉시 종료
- 정상 종료 시 락 파일 자동 정리, 비정상 종료(강제 종료/크래시) 시에도 OS가 프로세스 종료와 함께 락 자동 해제

---

## 동기화

### 동기화 케이스

#### 다운로드 (Dropbox → 앱)
| 케이스 | 방식 |
|--------|------|
| 앱 시작 | `syncFromDropbox()` 즉시 |
| 메뉴 클릭 (같은 메뉴 재클릭 포함) | `syncFromDropboxIfNeeded()` — 1분 쿨다운 적용 |
| 이전 종료 시 업로드 실패 (`pending_upload=true`) | 다운로드 후 자동 재업로드 |
| 수동 동기화 버튼 클릭 | `syncFromDropbox()` + `syncToDropbox()` |

#### 업로드 (앱 → Dropbox)
| 케이스 | 방식 |
|--------|------|
| 생성/수정/삭제/완료토글 (전 항목 유형) | `notifyChanged()` → 3초 디바운스 → `syncToDropbox()` |
| 5분 주기 타이머 | `while(isActive) delay(5분)` → `syncToDropbox()` |
| 앱 종료 (`onCloseRequest`) | `syncToDropbox()` 5초 타임아웃, 실패 시 `pending_upload=true` 저장 |
| 수동 동기화 버튼 클릭 | `syncToDropbox()` 즉시 |

### 동기화 상태 아이콘 (사이드바)
- `IDLE`: 동기화 / `PENDING`: 업로드 대기 / `SYNCING`: 동기화 중 / `SUCCESS`: 완료 / `FAILED`: 실패

### 안전장치
- `categories` 배열이 비어있으면 삭제 로직 스킵 (동기화 장애 시 전체 삭제 방지)
- 종료 시 업로드 실패 → `pending_upload` 플래그 저장 → 다음 시작 시 자동 재시도

### CSV Export / Import
- 체크리스트 하위항목 완료여부 (`✅`/`❌`) import 시 반영

---

## 화면 구성

### 좌측 네비게이션 (너비 드래그 조절 가능: 160~320dp)
- **오늘** — 5섹션, 완료숨김 토글
- **전체** — 기본보기 범위 내 전체, 완료숨김 토글
- **미완료** — 미완료 항목 (D-0 포함)
- **완료** — 완료 항목 (D-0 제외)
- **카테고리별** — 해당 항목 + 메모, 완료숨김 토글
- **미지정** — 카테고리 없는 항목, 완료숨김 토글
- **메모** — 수정일↓ / 카테고리 / 제목 정렬
- 하단: 동기화 상태 아이콘 + 수동 동기화 버튼

### 우측 패널 (오버레이 방식)
- 할일·체크리스트·D-Day·메모 생성/편집
- 패널 좌측 경계 드래그로 너비 조절 (280~700dp)
- 헤더 `←/→` 버튼으로 최대/기본 너비 토글 (기본 340dp ↔ 최대 700dp)
- 한 번에 하나의 패널만 열림

---

## 기술 스택

| 항목 | 내용 |
|------|------|
| 언어 | Kotlin |
| UI | Compose Desktop (Multiplatform) |
| DB | SQLDelight |
| 비동기 | Kotlin Coroutines / Flow |
| 동기화 | Dropbox API (JSON, per-type 배열) |
| 설정 저장 | Java Preferences API (`com/done/todomgr/repeat`) |
| 빌드 | Gradle KMP |

---

## 빌드 & 배포

```bash
./gradlew packageDmg    # macOS
./gradlew packageMsi    # Windows
./gradlew run           # 실행
```

GitHub Actions (`build-desktop.yml`): `main` 브랜치 push, `v*` 태그 push, 수동 실행(`workflow_dispatch`) 시 macOS DMG + Windows MSI 자동 빌드
- macOS(`build-mac`)와 Windows(`build-windows`) 두 Job이 병렬 실행
- 버전 태그는 3자리(`v4.0.1`) 형식만 인식, 그 외(브랜치 push 등)는 기본값 `1.0.0` 사용
- 태그 push(`refs/tags/*`) 시 GitHub Release에 산출물 자동 첨부 (`softprops/action-gh-release`)
- 워크플로우 파일이 기존 `build.yml` + `build-desktop.yml` 2개에서 `build-desktop.yml` 1개로 통합됨

---

## 설정 저장 키 (`Java Preferences: com/done/todomgr/repeat`)

| 키 | 설명 |
|----|------|
| `view_range` | 기본보기 범위 (`prev_next` / `all`) |
| `hide_completed` | 완료숨김 상태 (오늘/전체/카테고리 공통) |
| `pending_upload` | 종료 시 업로드 미완료 플래그 |
| `top_key` | Top 고정 항목 키 |
| `max_attachment_bytes` | 첨부파일 최대 크기 |
| `wifi_only_upload` | Wi-Fi 전용 업로드 여부 |
| `daily/weekly/monthly_count` | 반복 횟수 |
| `weekly_day` / `monthly_day` | 반복 요일/일 |

---

## 데이터 구조 (Dropbox JSON)

```
tasks / checklists / items / ddays / memos / categories / deleted_ids / attachments
```

- `deleted_ids`: `{ id, type, deletedAt }` — type: `task` | `checklist` | `dday` | `memo`
- `categories`: remote 비어있으면 삭제 스킵
- 모든 항목 타입에 `isLocked` 필드 포함

## 구글 캘린더 연동 (v16)

- 설정 → "구글 캘린더"에서 OAuth 클라이언트 ID/보안 비밀(구글 콘솔의 '데스크톱 앱' 유형)을 입력하고 "구글 계정 연결"
- 브라우저에서 로그인 후 승인하면 로컬 루프백(127.0.0.1)으로 응답을 받아 리프레시 토큰을 저장 (Java Preferences `com/done/todomgr/gcal`)
- 범위: `calendar.events` / 캘린더 ID 기본값 `primary` (설정에서 변경 가능)
- 할일 패널의 "구글 캘린더에 등록" 스위치: 켜고 저장하면 일정 추가, 이미 등록된 할일은 수정(patch), 끄면 삭제
- 일정 ID(`googleEventId`)는 tasks 테이블과 Dropbox JSON(`tasks[].googleEventId`)에 저장되어 기기 간 공유
- 날짜 규칙: 시작+마감 → 종일 기간 / 마감+시간 → 1시간 일정 / 마감만 → 종일 / 시작만 → 시작일 종일
- 반복 할일은 대상 아님 (반복으로 바꾸면 기존 일정 삭제), 할일 삭제 시 일정도 삭제
- 구글 콘솔이 '테스트' 상태면 리프레시 토큰이 7일 후 만료 → 설정에서 다시 연결
- DB: `tasks.googleEventId TEXT` 컬럼을 .sq 맨 끝에 추가 (ALTER TABLE 순서와 일치)
- (v17) 저장 흐름: 할일을 먼저 저장 → "반영 중…" 표시 → 구글 캘린더 반영(최대 10초) → 결과 확인 후 닫기. 반영 실패 시 할일은 저장된 상태로 실패 메시지와 "닫기" 버튼 표시

## 버전 관리 (v4.2.1)
- 기본 버전은 루트의 `version.properties` (`version=4.2.1`). 릴리스 태그(`v4.2.1`)로 빌드하면 태그 값이 우선합니다.
- 설정 화면 ABOUT 는 빌드된 같은 버전을 자동으로 표시합니다 (JVM 속성 `todomgr.version`).
- 안드로이드와 함께 올릴 때는 `bump-version.sh <버전> <안드로이드 폴더> <데스크탑 폴더>` 를 실행하세요.
- 태그가 아닌 빌드(push main)도 `version.properties` 의 버전으로 설치 파일이 만들어집니다 (build-desktop.yml 반영).
