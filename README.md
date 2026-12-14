# METAR / TAF / NOTAM 안드로이드 위젯

같은 코드에서 **앱 2개**가 빌드됩니다. 설정·저장공간이 완전히 따로라 서로 영향을 주지 않아요.

| 앱 | 파일 | 내용 |
|---|---|---|
| METAR TAF (파란 아이콘) | METAR.apk | 조회 화면 + METAR/TAF 위젯 (기본 RKSI) |
| RKRR NOTAM (주황 아이콘) | NOTAM.apk | NOTAM 화면 + NOTAM 위젯 (RKRR 전체 고정) + 새 NOTAM 알림 |

v1.x(앱 1개짜리)를 쓰던 경우 그 앱은 지우고 두 앱을 새로 설치하세요.

## NOTAM 위젯

- 범위 고정: **인천 FIR(RKRR) + 국내 민간공항 16곳** 유효 NOTAM을 스크롤 목록으로 표시 (공항 · 번호 · 한글 요약 · 종료시각 · E) 본문)
- Q-code를 "활주로 · 폐쇄", "ILS · U/S"처럼 풀어서 표시
- **30분마다** 백그라운드 확인 → 새 NOTAM은 맨 위에 노란 **NEW** 표시(24시간), **알림**도 옴
- 처음 추가할 때 이미 떠 있던 NOTAM은 '새 것'으로 치지 않음 (알림 폭탄 방지)
- 항목(제목)을 누르면 그 NOTAM 전문, 상단을 누르면 전체 목록 + 검색(RKSI, RWY, CLSD 등). 목록에서도 제목을 누르면 전문
- 앱 서랍의 **NOTAM** 아이콘으로 위젯 없이도 조회 가능
- 출처: **국토교통부 항공정보통합관리(AIM)** 국내 유효 항공고시보 (aim.koca.go.kr). 공식 Open API가 아니라 AIM 웹 화면이 쓰는 검색 주소를 사용하므로, 호출은 30분 간격으로 넉넉히 두고 출처를 표시합니다. AIM 쪽이 바뀌면 수정이 필요할 수 있어요

## METAR / TAF 위젯 (2x4)

- 앱에서 조회한 공항(맨 앞)을 위젯이 따라감 — RKSS를 조회하면 위젯도 RKSS로 바뀜
- 오른쪽: 바람 다이얼(활주로 방향 포함), 정풍/측풍 성분(H=정풍, X=측풍, 괄호=돌풍 측풍), 시정·운고

- 비행 카테고리 색 표시: ● VFR 초록 · MVFR 파랑 · IFR 빨강 · LIFR 보라
- 관측시각 Z + KST 같이 표시
- TAF는 FM/BECMG/TEMPO/PROB마다 줄바꿈
- 30분마다 자동 갱신, **↻** 누르면 즉시 갱신
- 위젯을 누르면 상세 화면 → 여러 공항 한꺼번에 조회, 길게 눌러 복사 가능
- 자료: NOAA Aviation Weather Center (aviationweather.gov) · 키 불필요

> 참고용입니다. 운항 판단은 공식 기상 브리핑으로 하세요.

## 설치 방법 (PC·Android Studio 없이)

1. GitHub에서 새 저장소를 만들고 이 폴더 내용을 그대로 올리기
   - **PC 브라우저**에서 Add file → Upload files 에 압축 푼 폴더 안의 파일·폴더를 통째로 끌어다 놓는 게 제일 쉬워요
     (폰 브라우저는 폴더 업로드가 안 되는 경우가 많음)
   - `.github` 폴더가 숨김이라 빠지기 쉬우니 꼭 같이 올렸는지 확인
2. 저장소의 **Actions** 탭 → "Build APK" 가 자동으로 돎 (3~5분)
   - 안 돌면 Actions 탭 → Build APK → **Run workflow**
3. 끝나면 저장소 **Releases** → 최신 항목의 **METAR.apk**, **NOTAM.apk** 를 폰에서 다운로드
4. 설치 중 "출처를 알 수 없는 앱" 경고 → 브라우저(또는 파일 앱)에 설치 허용
5. 홈 화면 빈 곳 길게 누르기 → **위젯** → "METAR TAF" 앱 → **METAR / TAF** 또는 **NOTAM** 위젯을 끌어다 놓기
6. NOTAM 위젯을 처음 놓을 때 **알림 허용**을 눌러야 새 NOTAM 알림이 와요

METAR 위젯 공항을 바꾸려면 위젯을 눌러 조회 화면에서 원하는 공항을 맨 앞에 넣고 조회하세요.
위젯 크기는 길게 눌러 늘리면 TAF가 더 많이 보여요.

## 수정해서 다시 빌드하기

코드를 고쳐 GitHub에 올리면 자동으로 새 APK가 Releases에 생깁니다.
같은 서명키(`app/wx.keystore`)를 쓰기 때문에 기존 앱을 지우지 않고 덮어 설치됩니다.
(이 키는 개인 설치용입니다. 앱을 Play 스토어에 올릴 계획이면 새 키를 만들어 비공개로 관리하세요.)

## 파일 구조

```
app/src/main/java/kr/dispatch/wxwidget/
  Wx.java             METAR/TAF 조회, 비행 카테고리 계산, TAF 정리, 캐시
  WxWidget.java       홈 화면 위젯 (갱신·그리기)
  ConfigActivity.java 위젯 추가 시 공항 코드 입력
  DetailActivity.java 여러 공항 상세 보기
app/src/main/res/layout/widget.xml   위젯 모양
.github/workflows/build.yml          APK 자동 빌드
```

## 알아 둘 점

- METAR 위젯은 안드로이드 제한 때문에 30분 간격, NOTAM은 30분 간격입니다.
- 더 빠른 NOTAM 알림이 필요하면 텔레그램 봇을 서버에서 돌리는 쪽이 낫습니다.
- 갱신 사이에 나온 SPECI는 ↻로 확인하세요.
- 배터리 최적화가 강한 폰(삼성 등)은 자동 갱신이 늦어질 수 있어요. 설정 → 앱 → METAR TAF → 배터리 → "제한 없음"으로 두면 좋아요.
