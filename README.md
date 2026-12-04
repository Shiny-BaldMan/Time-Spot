# 타임스팟 (Time Spot)

지금의 기억을 **장소와 함께 캡슐로 묻고**, 약속한 미래의 시간에 열어보는 Android 앱입니다.
친구에게 캡슐을 공유하면, 친구는 열람 시간이 지난 뒤에만 내용을 볼 수 있습니다.

## 주요 기능

| 기능 | 설명 |
|---|---|
| 계정 | 닉네임 + 비밀번호 회원가입·로그인 (Firebase Authentication) |
| 지도 | 현재 위치와 내 캡슐·공유받은 캡슐을 Google 지도에 마커로 표시 |
| 캡슐 작성 | 제목·장소·내용·열람 시각 입력 → 현재 위치를 지도로 확인한 뒤 저장 |
| 캡슐 목록 | "열람 가능 / 기다리는 중" 구분, 남은 시간 표시, 열람 시각 이후 삭제 |
| 친구 | 닉네임으로 요청, 수락·거절, 즐겨찾기, 삭제 |
| 공유 | 캡슐당 최대 8명 공유. 친구는 **열람 시각 전에는 내용을 읽을 수 없음** (서버 규칙으로 강제) |
| 체험 모드 | 로그인 없이 기기 안에만 저장되는 캡슐 체험 |

## 실행 방법

1. Android Studio에서 프로젝트를 엽니다. Gradle JDK는 17 또는 21로 설정합니다.
2. 프로젝트 루트의 `local.properties`에 지도 API 키를 추가합니다. (`local.properties.example` 참고)

   ```properties
   MAPS_API_KEY=발급받은_키
   ```

   키는 팀 내부 채널로만 공유하고 **절대 커밋하지 않습니다.** 키가 없으면 앱은 실행되고 지도 화면에 안내 문구만 표시됩니다.
3. Gradle 동기화 후 Android 7.0(API 24) 이상 기기 또는 에뮬레이터에서 실행합니다.

명령줄 빌드 (Windows):

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest
```

Firebase 설정과 Firestore 규칙 배포는 [FIREBASE_SETUP.md](FIREBASE_SETUP.md), 구조와 남은 작업은 [IMPLEMENTATION.md](IMPLEMENTATION.md)를 참고하세요.

## 기술 스택

- Kotlin, Android View (코드로 화면 구성), Material Components
- Firebase Authentication, Cloud Firestore
- Google Maps JavaScript API (WebView), Android LocationManager

## 지도 API 키 관리

- 지도는 WebView 안에서 Maps **JavaScript** API로 그립니다. 그래서 키에 "Android 앱" 제한을 걸어도 효과가 없습니다.
- Google Cloud 콘솔에서 키의 **API 제한을 Maps JavaScript API 하나로** 두고, **일일 할당량 상한**을 설정하세요.
- 과거 커밋에 키가 노출된 적이 있으므로, 그 키는 삭제하고 새 키를 발급해 사용합니다.
