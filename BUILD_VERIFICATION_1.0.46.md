# Plex Play Universal 1.0.46 검증 기록

- 앱 ID `io.mirr.plexplay.universal`, 버전 코드 47
- `testDebugUnitTest`: 43개 스위트, 475개 통과, 실패·오류·건너뜀 없음
- `assembleRelease` 성공; `compileDebugAndroidTestKotlin` 성공, Android 기기 테스트는 실행하지 않음
- 이전 버전과 동일한 인증서의 APK 서명 및 정렬 확인
- VLC ABI: arm64-v8a, armeabi-v7a, x86, x86_64. MPV ABI: arm64-v8a, armeabi-v7a, x86_64
- APK 크기: 161,015,688 bytes
- APK SHA-256: `8d3258ad675f4d11e16c843f175bfd093d4d1d427d345728eb4b5c52c1d109cd`
- 인증서 SHA-256: `74c178f3841343954e4a6c74223c4ef06df5cef270485c557d4f915f389845e2`

연속 탐색 목표 누적·반대 방향·길게 누르기 전환·비동기 시계 보존 및 MPV 로딩 중 탐색의 단위 테스트를 수행했습니다. Android 휴대폰에 v1.0.45에서 v1.0.46으로 업데이트한 후 설치된 버전과 APK SHA-256이 배포 파일과 일치함을 확인했습니다. 실제 휴대폰과 OTT의 버튼 조작, 원격 영상의 스킵 지연 및 서버 부하는 측정하지 않았습니다.
