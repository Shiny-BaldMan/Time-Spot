# 캡슐 사진 첨부 + 상세 화면 개선 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 캡슐에 사진 0~5장을 첨부하고, 열린 캡슐 상세 화면을 정보가 잘 구분되는 레이아웃으로 바꾼다.

**Architecture:** 사진은 압축 후 Firebase Storage `capsules/{ownerUid}/{capsuleId}/{i}.jpg`에 올리고 캡슐 문서에 `photoPaths`만 저장한다. 친구의 읽기 권한은 Storage 규칙이 Firestore 캡슐 문서를 조회해 서버 시각으로 판단한다. 체험 모드는 같은 압축 결과를 `filesDir/capsule_photos/`에 저장한다. 상세 화면은 `CapsuleDetail` 데이터 클래스로 로컬/클라우드를 통일하고 별도 파일에서 그린다.

**Tech Stack:** Kotlin, 코드로 구성하는 Android View(기존 방식), Firebase Auth/Firestore/Storage(BoM 33.16.0), AndroidX Photo Picker(`ActivityResultContracts.PickMultipleVisualMedia`), ViewPager2, ExifInterface, JUnit4.

**Spec:** `docs/superpowers/specs/2026-12-05-capsule-photos-design.md`

## Global Constraints

- 캡슐당 사진 최대 **5장**, 파일명 `0.jpg`~`4.jpg`
- 압축: 긴 변 최대 **1600px**, JPEG 품질 **80**, EXIF 회전 반영
- Storage 업로드 한도 장당 **5MB 미만**, `contentType` `image/*`
- Storage 경로 `capsules/{ownerUid}/{capsuleId}/{i}.jpg`, Firestore 필드명 `photoPaths`
- 저장소 권한 요청 금지 (Photo Picker만 사용)
- 친구는 `opensAt <= request.time`(서버 시각) 전에는 사진을 읽을 수 없음
- 업로드 하나라도 실패 → 이미 올린 사진 삭제, 캡슐 문서 미생성
- minSdk 24 / targetSdk 35, 기존 `spot_*` 색상과 둥근 모서리(12~14dp) 스타일 유지
- 사용자 노출 문구(그대로 사용): `+ 사진 추가 (n/5)`, `사진 올리는 중 k/n…`, `{닉네임}님이 공유한 캡슐`, `사진 N장이 함께 잠겨 있어요`, `남긴 이야기`, `최대 5장까지 넣을 수 있어요.`
- 날짜 줄 형식(구현자 결정 고정): `2026.12.04 묻음 · 2026.12.05 18:44 열림` (묻은 날을 모르면 `2026.12.05 18:44 열림`만)

## Review Focus

1. 남은 칸보다 많이 고름(예: 3장 있는데 4장 선택) → 앞에서부터 2장만 추가, 토스트 `최대 5장까지 넣을 수 있어요.` — Task 1 `acceptPicked` 테스트
2. 큰 세로 사진(4000×3000, EXIF 90° 회전) → 1200×1600으로 똑바로, 5MB 미만 — Task 1 `scaledSize` 테스트 + Task 6 수동 확인
3. 업로드 도중 네트워크 끊김 → 캡슐 미생성, 올린 사진 정리, 저장 버튼 다시 활성화 — Task 3 `rollbackTargets` 테스트 + Task 6 비행기 모드 수동 확인
4. 친구가 잠긴 캡슐 상세를 열람 → 사진 요청 자체를 하지 않음, 열린 뒤에는 표시 — Task 5 `photosToLoad` 테스트 + Task 6 두 계정 수동 확인
5. 사진 기능 이전에 만든 캡슐(`photoPaths` 없음, 이상한 값) → 사진 영역 없이 정상 표시 — Task 1 `photoPathsFrom` 테스트

---

### Task 1: 사진 처리 공통 로직 + 의존성

**Files:**
- Create: `app/src/main/java/com/timespot/app/CapsulePhotos.kt`
- Create: `app/src/test/java/com/timespot/app/CapsulePhotosTest.kt`
- Modify: `gradle/libs.versions.toml`, `app/build.gradle.kts` (dependencies)

**Interfaces:**
- Produces (object `CapsulePhotos`):
  - `const val MAX_PHOTOS = 5`, `MAX_EDGE = 1600`, `JPEG_QUALITY = 80`, `MAX_BYTES = 5L * 1024 * 1024`
  - `fun scaledSize(width: Int, height: Int, maxEdge: Int = MAX_EDGE): Pair<Int, Int>`
  - `fun sampleSizeFor(width: Int, height: Int, maxEdge: Int = MAX_EDGE): Int` — 2의 거듭제곱, 디코딩 결과 긴 변이 `maxEdge` 이상 유지되는 최대값
  - `fun storagePath(ownerUid: String, capsuleId: String, index: Int): String` — index ∉ 0..4면 `IllegalArgumentException`
  - `fun <T> acceptPicked(currentCount: Int, picked: List<T>): Pair<List<T>, Boolean>` — (추가할 것, 잘렸는지)
  - `fun photoPathsFrom(raw: Any?): List<String>` — String만 남기고 최대 5개
  - `fun compress(context: Context, uri: Uri): ByteArray` — Android 전용(단위 테스트 없음): `sampleSizeFor`로 디코딩 → EXIF 회전 → `scaledSize`로 축소 → JPEG 80

- [ ] **Step 1: 의존성 추가** — `libs.versions.toml`에 `viewpager2 = "1.1.0"`, `exifinterface = "1.3.7"` 와 라이브러리 항목, `build.gradle.kts`에 `implementation("com.google.firebase:firebase-storage")`, `implementation(libs.androidx.viewpager2)`, `implementation(libs.androidx.exifinterface)`.
- [ ] **Step 2: 실패하는 테스트 작성** (`CapsulePhotosTest`)

```kotlin
@Test fun scaledSize_landscapeLarge() = assertEquals(1600 to 1200, CapsulePhotos.scaledSize(4000, 3000))
@Test fun scaledSize_portraitLarge() = assertEquals(1200 to 1600, CapsulePhotos.scaledSize(3000, 4000))
@Test fun scaledSize_smallUnchanged() = assertEquals(800 to 600, CapsulePhotos.scaledSize(800, 600))
@Test fun sampleSize_keepsAtLeastMaxEdge() {
    assertEquals(2, CapsulePhotos.sampleSizeFor(4000, 3000))   // 2000px ≥ 1600
    assertEquals(1, CapsulePhotos.sampleSizeFor(1600, 1200))
    assertEquals(4, CapsulePhotos.sampleSizeFor(8000, 6000))
}
@Test fun storagePath_format() =
    assertEquals("capsules/u1/c1/4.jpg", CapsulePhotos.storagePath("u1", "c1", 4))
@Test(expected = IllegalArgumentException::class) fun storagePath_rejectsSixth() { CapsulePhotos.storagePath("u1", "c1", 5) }
@Test fun acceptPicked_trimsToRemaining() =
    assertEquals(listOf("a", "b") to true, CapsulePhotos.acceptPicked(3, listOf("a", "b", "c", "d")))
@Test fun acceptPicked_fitsAll() = assertEquals(listOf("a") to false, CapsulePhotos.acceptPicked(0, listOf("a")))
@Test fun acceptPicked_full() = assertEquals(emptyList<String>() to true, CapsulePhotos.acceptPicked(5, listOf("a")))
@Test fun photoPathsFrom_handlesLegacyAndJunk() {
    assertEquals(emptyList<String>(), CapsulePhotos.photoPathsFrom(null))
    assertEquals(emptyList<String>(), CapsulePhotos.photoPathsFrom("x"))
    assertEquals(listOf("a", "b"), CapsulePhotos.photoPathsFrom(listOf("a", 3, null, "b")))
    assertEquals(5, CapsulePhotos.photoPathsFrom(List(7) { "p$it" }).size)
}
```

- [ ] **Step 3: 실패 확인** — Run: `.\gradlew.bat :app:testDebugUnitTest --tests com.timespot.app.CapsulePhotosTest` → FAIL (unresolved reference `CapsulePhotos`)
- [ ] **Step 4: `CapsulePhotos.kt` 구현** (위 Interfaces 그대로; `compress`는 `ExifInterface(contentResolver.openInputStream(uri))`의 `rotationDegrees`를 `Matrix.postRotate`로 반영)
- [ ] **Step 5: 통과 확인** — 같은 명령 → PASS, 이어서 `.\gradlew.bat :app:assembleDebug` → BUILD SUCCESSFUL
- [ ] **Step 6: Commit** — `git commit -m "사진 압축·경로·선택 개수 공통 로직 추가"`

### Task 2: 보안 규칙 (Firestore + Storage)

**Files:**
- Modify: `firestore.rules:149-168` (`validCapsule`)
- Create: `storage.rules`
- Modify: `firebase.json` (`"storage": { "rules": "storage.rules" }`)

**Interfaces:**
- Consumes: 경로 형식 `capsules/{ownerUid}/{capsuleId}/{file}` (Task 1)
- Produces: 배포 가능한 규칙. 배포는 사용자가 직접(Task 6).

- [ ] **Step 1: `firestore.rules`** — 허용 키에 `'photoPaths'` 추가, `&& (!('photoPaths' in request.resource.data) || (request.resource.data.photoPaths is list && request.resource.data.photoPaths.size() <= 5))`
- [ ] **Step 2: `storage.rules` 작성** — `rules_version = '2'`, `match /capsules/{ownerUid}/{capsuleId}/{file}`:
  - `create`: `request.auth.uid == ownerUid && file.matches('[0-4]\\.jpg') && request.resource.size < 5 * 1024 * 1024 && request.resource.contentType.matches('image/.*')`
  - `delete`: `request.auth.uid == ownerUid`
  - `update`: `false`
  - `read`: 본인이거나, `firestore.get(/databases/(default)/documents/capsules/$(capsuleId)).data` 기준 `ownerUid` 일치 & `request.auth.uid in sharedWith` & `firestore.exists`로 `friendships/{a}__{b}` 또는 `{b}__{a}` 존재 & `opensAt <= request.time`
  - 그 외 경로 전부 거부
- [ ] **Step 3: 검토 확인** — `firestore.rules`의 `canRead()`와 같은 조건인지 줄 단위로 대조(친구 확인 문서 id 형식 `uidA + '__' + uidB` 동일). Firebase CLI가 있으면 `firebase deploy --only firestore:rules,storage --dry-run`으로 문법 검증, 없으면 Task 6 배포 시 검증.
- [ ] **Step 4: Commit** — `git commit -m "사진용 Storage 규칙 및 photoPaths 필드 허용"`

### Task 3: 클라우드 저장소 (업로드·롤백·삭제·다운로드)

**Files:**
- Modify: `app/src/main/java/com/timespot/app/CapsuleRepository.kt`
- Create: `app/src/test/java/com/timespot/app/CapsuleRepositoryLogicTest.kt`

**Interfaces:**
- Consumes: `CapsulePhotos.storagePath`, `photoPathsFrom`, `MAX_BYTES`
- Produces:
  - `SharedCapsule`에 `val photoPaths: List<String> = emptyList()`, `val createdAtMillis: Long? = null` 추가 (잠긴 공유 캡슐은 둘 다 기본값)
  - `fun create(title, place, content, opensAtMillis, sharedWith, lat, lng, photos: List<ByteArray>, onProgress: (done: Int, total: Int) -> Unit): Task<Void>` — 문서 id 먼저 발급 → 사진을 **순서대로** `putBytes`(`StorageMetadata` contentType `image/jpeg`) 하며 `onProgress` 호출 → 실패 시 `rollbackTargets`로 정리 후 원래 예외로 실패 → 전부 성공하면 기존 batch에 `photoPaths` 포함해 커밋. batch 실패 시에도 사진 정리.
  - `fun loadPhoto(path: String): Task<ByteArray>` — `getBytes(CapsulePhotos.MAX_BYTES)`
  - `delete(capsule)` — 내 캡슐이면 문서 삭제 성공 후 `photoPaths` 각각 best-effort 삭제
  - `companion fun rollbackTargets(uploaded: List<String>, failedIndex: Int): List<String>` — 실패 전까지 올라간 경로들(실패한 건 제외)

- [ ] **Step 1: 실패하는 테스트** — `rollbackTargets(listOf("a","b","c"), 2) == listOf("a","b")`, `rollbackTargets(listOf("a"), 0) == emptyList()`
- [ ] **Step 2: 실패 확인** — `.\gradlew.bat :app:testDebugUnitTest --tests com.timespot.app.CapsuleRepositoryLogicTest` → FAIL
- [ ] **Step 3: 구현** — 위 Interfaces. `toCapsule()`에서 `photoPaths = CapsulePhotos.photoPathsFrom(get("photoPaths"))`, `createdAtMillis = getTimestamp("createdAt")?.toDate()?.time`.
- [ ] **Step 4: 통과 + 빌드** — 테스트 PASS, `.\gradlew.bat :app:assembleDebug` 성공
- [ ] **Step 5: Commit** — `git commit -m "캡슐 사진 업로드·롤백·삭제·다운로드"`

### Task 4: 체험 모드 로컬 사진 저장 + 작성 화면 사진 선택

**Files:**
- Create: `app/src/main/java/com/timespot/app/LocalPhotoStore.kt`
- Create: `app/src/test/java/com/timespot/app/LocalPhotoStoreTest.kt`
- Modify: `app/src/main/java/com/timespot/app/MainActivity.kt` — 필드(launcher), `compose()`(451-654), `renderLocalCapsules` 삭제 분기(919-942)

**Interfaces:**
- Consumes: `CapsulePhotos.compress`, `acceptPicked`, `MAX_PHOTOS`; `CapsuleRepository.create(..., photos, onProgress)`
- Produces:
  - `class LocalPhotoStore(root: File)` — `fun save(capsuleKey: String, photos: List<ByteArray>): List<String>` (절대경로, `root/capsuleKey/{i}.jpg`), `fun load(path: String): ByteArray`, `fun delete(paths: List<String>)`; MainActivity는 `LocalPhotoStore(File(filesDir, "capsule_photos"))`
  - 로컬 캡슐 JSON에 `"photos": JSONArray(경로)`, `"createdAt": Long` 추가

- [ ] **Step 1: 실패하는 테스트** (`TemporaryFolder` 사용) — save 2장 → 파일 2개 존재, `load` 바이트 일치; `delete` 후 파일 없음; 빈 리스트 save → 빈 결과, 폴더 미생성
- [ ] **Step 2: 실패 확인** — `--tests com.timespot.app.LocalPhotoStoreTest` → FAIL
- [ ] **Step 3: `LocalPhotoStore` 구현** → 테스트 PASS
- [ ] **Step 4: 작성 화면** — `registerForActivityResult(PickMultipleVisualMedia(CapsulePhotos.MAX_PHOTOS))`를 Activity 필드로 등록(`ImageOnly`). `compose()`에서 "열람 날짜와 시간 선택" 버튼 아래에 `+ 사진 추가 (n/5)` 버튼 + 가로 `HorizontalScrollView` 썸네일 줄(72dp, 둥근 모서리, 우상단 ✕로 제거). 5장이면 버튼 비활성. 선택 결과는 `acceptPicked`로 자르고 잘렸으면 토스트. 선택 Uri 목록은 화면 상태(`selectedPhotoUris`)로 보관.
- [ ] **Step 5: 저장 연결** — 위치 확인 후 `storeCapsule`에서 백그라운드 스레드로 `compress` → 클라우드는 `create(..., photos) { k, n -> 버튼 문구 "사진 올리는 중 k/n…" }`(메인 스레드에서 갱신), 실패 시 버튼 원래대로 + 오류 토스트. 체험 모드는 `LocalPhotoStore.save(UUID, bytes)`. 사진 0장이면 기존 흐름 그대로.
- [ ] **Step 6: 로컬 삭제** — 체험 캡슐 삭제 시 `photos` 경로도 `delete`
- [ ] **Step 7: 빌드 + 설치 확인** — `.\gradlew.bat :app:testDebugUnitTest :app:installDebug` 성공. 에뮬레이터에서 체험 모드로 사진 2장 선택 → 썸네일 2개, `+ 사진 추가 (2/5)` 표시
- [ ] **Step 8: Commit** — `git commit -m "캡슐 작성 화면 사진 선택(최대 5장) 및 체험 모드 로컬 저장"`

### Task 5: 캡슐 상세 화면 개선 + 사진 보기

**Files:**
- Create: `app/src/main/java/com/timespot/app/CapsuleDetailView.kt`
- Create: `app/src/test/java/com/timespot/app/CapsuleDetailTextTest.kt`
- Modify: `app/src/main/java/com/timespot/app/MainActivity.kt` — `detail()`(656-676), `renderLocalCapsules`/`renderCloudCapsules`의 `open` 람다

**Interfaces:**
- Consumes: `SharedCapsule.photoPaths/createdAtMillis`, `CapsuleRepository.loadPhoto`, `LocalPhotoStore.load`
- Produces:
  - `data class CapsuleDetail(val title: String, val sharedBy: String?, val place: String, val content: String, val opensAtMillis: Long, val createdAtMillis: Long?, val photoRefs: List<String>, val isOwn: Boolean)`
  - `object CapsuleDetailText` — `fun metaLine(createdAt: Long?, opensAt: Long): String`, `fun sharedChip(nickname: String): String`, `fun lockedPhotoHint(count: Int, isOwn: Boolean): String?`(0장이거나 친구 캡슐이면 null), `fun pageLabel(index: Int, total: Int): String`(`"1/3"`), `fun photosToLoad(detail: CapsuleDetail, now: Long): List<String>`(잠겼으면 빈 리스트)
  - `fun interface PhotoLoader { fun load(ref: String, done: (ByteArray?) -> Unit) }`
  - `fun renderOpenDetail(activity: AppCompatActivity, body: LinearLayout, detail: CapsuleDetail, loader: PhotoLoader)` 와 `fun showPhotoViewer(activity: AppCompatActivity, bitmaps: List<Bitmap>, start: Int)`
  - MainActivity `detail(d: CapsuleDetail)`로 시그니처 변경

- [ ] **Step 1: 실패하는 테스트** (`TimeZone` `Asia/Seoul` 고정)

```kotlin
// createdAt = 2026-12-04 11:24, opensAt = 2026-12-05 18:44 (KST)
assertEquals("2026.12.04 묻음 · 2026.12.05 18:44 열림", CapsuleDetailText.metaLine(created, opens))
assertEquals("2026.12.05 18:44 열림", CapsuleDetailText.metaLine(null, opens))
assertEquals("user1234님이 공유한 캡슐", CapsuleDetailText.sharedChip("user1234"))
assertEquals("사진 3장이 함께 잠겨 있어요", CapsuleDetailText.lockedPhotoHint(3, isOwn = true))
assertNull(CapsuleDetailText.lockedPhotoHint(0, isOwn = true))
assertNull(CapsuleDetailText.lockedPhotoHint(3, isOwn = false))
assertEquals("2/5", CapsuleDetailText.pageLabel(1, 5))
assertEquals(emptyList<String>(), CapsuleDetailText.photosToLoad(lockedDetail, now))
assertEquals(listOf("p0", "p1"), CapsuleDetailText.photosToLoad(openDetail, now))
```

- [ ] **Step 2: 실패 확인** — `--tests com.timespot.app.CapsuleDetailTextTest` → FAIL
- [ ] **Step 3: `CapsuleDetailText` 구현** → PASS
- [ ] **Step 4: `renderOpenDetail`** — 위→아래: 공유 칩(`sharedBy != null`일 때, 둥근 배경 `spot_*` 강조색) · 제목 26sp 굵게 · `📍 장소` 16sp · `🗓 metaLine` 14sp muted · 사진 있으면 ViewPager2(가로 꽉, 4:3, 14dp 둥근 모서리, 로딩 중 회색 자리표시, 실패 시 "사진을 불러오지 못했어요") + 2장 이상이면 점 + `pageLabel` · `남긴 이야기` 카드(흰 배경, 테두리 `spot_border`, 본문 17sp, `lineSpacingMultiplier` 1.4). 사진 누르면 `showPhotoViewer`(전체 화면 Dialog, 검은 배경, ViewPager2, 닫기 버튼). Bitmap 디코딩은 `inSampleSize`로 화면 너비에 맞춤.
- [ ] **Step 5: 잠긴 화면** — 기존 카운트다운 아래 `lockedPhotoHint`가 null이 아니면 표시. 잠긴 상태에선 `loadPhoto` 호출 금지(`photosToLoad` 사용).
- [ ] **Step 6: 연결** — 로컬: JSON → `CapsuleDetail(sharedBy=null, photoRefs=photos, isOwn=true)` + `LocalPhotoStore.load` 로더. 클라우드: `SharedCapsule` → `CapsuleDetail(sharedBy = if (own) null else ownerNickname, ...)` + `capsuleStore.loadPhoto` 로더. 기존 `"${ownerNickname}님의 캡슐 · "` 제목 접두어는 칩으로 대체해 제거.
- [ ] **Step 7: 빌드 + 화면 확인** — 테스트 PASS, `installDebug` 후 체험 모드 캡슐(사진 2장, 열람 시간 1분 뒤) 생성 → 잠긴 화면에 `사진 2장이 함께 잠겨 있어요` → 1분 뒤 자동 전환된 상세에서 사진 넘기기·전체 화면 확인, 스크린샷을 scratchpad에 저장해 레이아웃 검토
- [ ] **Step 8: Commit** — `git commit -m "캡슐 상세 화면 개선 및 사진 보기"`

### Task 6: 통합 확인 + 문서

**Files:**
- Modify: `IMPLEMENTATION.md` (남은 작업 3번 완료 처리, 코드 구조 표에 `CapsulePhotos.kt`, `LocalPhotoStore.kt`, `CapsuleDetailView.kt` 추가, `storage.rules` 배포 안내)

- [ ] **Step 1: 전체 테스트·빌드** — `.\gradlew.bat :app:testDebugUnitTest :app:installDebug` → 모두 PASS
- [ ] **Step 2: 사용자에게 규칙 배포 요청** — `firebase deploy --only firestore:rules,storage` (교차 서비스 권한 질문에 Yes). 배포 전까지 로그인 상태 사진 저장은 규칙에 막힘을 안내.
- [ ] **Step 3: 로그인 상태 수동 확인** (사용자 조작 필요 부분은 요청)
  - test1234: 사진 5장 캡슐 생성 → 진행 문구 `사진 올리는 중 k/5…` → 목록 복귀
  - 6장째 선택 시도 → 토스트, 4장 상태에서 3장 선택 → 1장만 추가
  - 비행기 모드에서 사진 캡슐 저장 → 실패 토스트, 캡슐 미생성, 버튼 복구
  - user1234에게 공유(열람 2분 뒤) → user1234로 잠긴 상세: 사진 힌트 없음·사진 요청 없음 → 열린 뒤 칩 `test1234님이 공유한 캡슐` + 사진 표시
  - 기존 "test" 캡슐(사진 없음) 상세 정상 표시
  - 사진 캡슐 삭제 → Storage 콘솔에서 폴더 비었는지 확인
- [ ] **Step 4: Commit** — `git commit -m "사진 첨부 구현 현황 문서 갱신"`
