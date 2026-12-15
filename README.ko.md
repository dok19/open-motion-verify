# OpenMotionVerify

Studio Genie의 Android 운동 검증 SDK입니다. GPS 품질, 이동 거리, 고도, 걸음 수, 가속도와 기압으로 구간을 평가합니다. 종료한 증거 요약을 Android Keystore로 서명해 앱 내부에 보관하며, Node.js 참조 서버는 서명과 센서 요약을 다시 검증합니다.

- **등산과 러닝**은 베타 검증을 지원합니다. **걷기와 사이클링**은 미리보기 정책으로 서버에서 보류합니다.
- 차량·승강기·케이블카 후보를 센서와 선택적 등산로 정보로 구분합니다. 기기나 입력에 따라 보류할 수 있으며 현장 성능은 아직 측정하지 않았습니다.
- 정상 인증은 신청한 등산에서 앱이 설정한 측량 기준점과 신뢰 가능한 평균해수면 고도를 사용합니다. 원시 GPS 경로를 수집해 서버로 보내지 않습니다.
- 앱이 오프라인으로 끝낸 기록은 서명 후 기기에 저장합니다. 전송과 계정 인증, 재시도 일정은 연동 앱이 담당합니다.
- Google Play 서비스와 Play Integrity 없이 핵심 기능을 사용할 수 있습니다.

## 실행

Android 10 이상에서 실행합니다. 빌드에는 JDK 17과 Android SDK 플랫폼 36이 필요합니다. 설치와 권한, 서명 후 재전송 예시는 [설치 가이드](docs/INSTALL.md)에 있습니다.

```powershell
.\gradlew.bat :sdk:android:testDebugUnitTest :sdk:android:assembleRelease :examples:android:assembleDebug
npm test
npm run demo
```

MountainMate에서 기존 알고리즘과 센서 수집을 추출했습니다. 기존 MountainMate와 격리 RunMate 검수판은 이전 SDK를 사용하며 이 독립 패키지로의 전환은 별도 작업입니다. 합성 테스트 통과율과 실기기 센서 정확도를 구분합니다.

[영문 README](README.md) · [API](docs/API.md) · [검증 결과](docs/TEST-REPORT.md) · [로드맵](ROADMAP.md) · [Apache-2.0](LICENSE)
