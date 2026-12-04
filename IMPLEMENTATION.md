# 타임스팟 구현 현황

## 코드 구조 (`app/src/main/java/com/timespot/app`)

| 파일 | 역할 |
|---|---|
| `MainActivity.kt` | 단일 Activity. 스플래시, 로그인, 지도, 캡슐 목록·작성·상세, 친구, 설정 화면을 코드로 구성 |
| `AuthRepository.kt` | 닉네임 → 내부 이메일 변환, 가입·로그인, 프로필과 닉네임 검색 인덱스 생성 |
| `SocialRepository.kt` | 친구 요청·수락·거절·삭제, 즐겨찾기, 거절 후 재요청 쿨다운(7일) |
| `CapsuleRepository.kt` | 캡슐 생성·조회·삭제, 공유 참조(`sharedCapsules`) 관리 |
| `LocationTracker.kt` | 지도용 연속 위치 업데이트, 캡슐 저장용 1회 위치 측정 |
| `MapHtml.kt` | Google Maps JS 페이지(메인 지도, 위치 미리보기). 마커 정보는 HTML 이스케이프 처리 |
| `CapsuleCards.kt` | 캡슐 목록 카드, 로딩·빈 상태 화면, 남은 시간 표기, `dp` 변환 |
| `CapsulePhotos.kt` | 사진 개수(최대 5장)·압축(긴 변 1600px, JPEG 80, EXIF 회전)·Storage 경로 규칙 |
| `PhotoPickerRow.kt` | 작성 화면의 `+ 사진 추가 (n/5)` 버튼과 썸네일 줄 |
| `LocalPhotoStore.kt` | 체험 모드 사진을 앱 내부 저장소(`filesDir/capsule_photos/`)에 저장 |
| `CapsuleDetailView.kt` | 열린 캡슐 상세(공유 칩·제목·장소·날짜·사진 넘기기·남긴 이야기)와 전체 화면 사진 보기 |

패키지(namespace)는 `com.timespot.app`입니다. 설치 ID(`applicationId`)는 Firebase에 등록된 `com.example.timecaptule`를 유지합니다. 아래 "배포 전 할 일"을 참고하세요.

## 보안 설계 요약

- 공유 캡슐의 열람 시간 잠금은 Firestore 규칙에서 **서버 시각(`request.time`)** 으로 검사합니다. 기기 시간을 바꿔도 친구의 캡슐을 미리 읽을 수 없습니다.
- 잠긴 공유 캡슐은 본문을 읽지 않고, 공유 참조(보낸 사람, 열람 시각)만으로 목록에 표시합니다.
- 지도에는 제목·장소·좌표만 전달하고, 본문은 전달하지 않습니다. 말풍선 텍스트는 HTML 이스케이프 처리합니다.
- 캡슐 사진은 Storage `capsules/{ownerUid}/{capsuleId}/{0-4}.jpg`에 저장합니다. `storage.rules`가 Firestore 캡슐 문서를 조회해, 친구는 공유 대상·친구 관계·**서버 시각 기준 열람 시간**이 모두 맞을 때만 읽을 수 있습니다. 공개 다운로드 URL은 쓰지 않습니다.
- 사진 업로드가 하나라도 실패하면 올린 사진을 지우고 캡슐 문서를 만들지 않습니다.
- 거절된 친구 요청은 보낸 사람이 7일 동안 지울 수 없어서, 그 기간에는 다시 요청할 수 없습니다. 받은 사람은 언제든 정리할 수 있습니다.
- 체험 모드 캡슐은 기기 SharedPreferences에만 저장되며, 기기 시간 기반 잠금이라 보안 경계가 아닙니다.

## 남은 작업

1. **화면 분리**: 화면별 Fragment와 ViewModel로 나누고, 회전 시 작성 중 초안을 유지합니다(SavedStateHandle).
2. **지도 네이티브 전환(선택)**: WebView + JS API 대신 Maps SDK for Android를 쓰면 키에 Android 앱 제한을 걸 수 있습니다.
3. **규칙 테스트**: Firestore·Storage 에뮬레이터와 `@firebase/rules-unit-testing`으로 공유·잠금·친구 요청·사진 읽기 규칙을 자동 테스트합니다.
4. 실제 로고와 이미지, 스플래시를 정리합니다.
5. **사진 저장소 남용·고아 파일 정리**: 규칙은 사진을 본인 폴더, 캡슐 문서 생성 전, 장당 5MB, 5장으로 제한하지만, 가입만 하면 가짜 캡슐 id로 업로드할 수 있고 오프라인 롤백이 실패하면 사진이 남을 수 있습니다. App Check 적용과 문서 없는 사진 폴더를 지우는 예약 Cloud Function, 예산 알림을 추가합니다.

## 배포 전 할 일

- 보안 규칙 배포: `firebase deploy --only firestore:rules,storage`. 처음 배포할 때 Storage 규칙이 Firestore를 조회하도록 허용할지 묻는 질문에 Yes를 선택합니다.

- Firebase 콘솔에서 새 패키지명(예: `com.timespot.app`)으로 Android 앱을 추가하고, 새 `google-services.json`을 받은 뒤 `applicationId`를 변경합니다. `com.example.*`로는 Google Play에 출시할 수 없습니다.
- 지도 API 키 제한과 할당량 설정을 확인합니다(README 참고).

## 제품 결정 필요

- 열람할 때 지정 위치 근처에 있어야 하는지, 시간만 지나면 어디서나 열 수 있는지
- 이메일·전화번호 없는 계정의 비밀번호 분실 복구 방식
- 친구 관계를 해제했을 때 이미 공유한 캡슐의 권한 처리(현재는 해제하면 읽을 수 없음)
