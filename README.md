# tft-meta-data

TFT 메타 도우미 앱이 받아 가는 자료 저장소예요. 지범님 개인용이에요.

- `docs/meta.json`: 덱·시너지·아이템·증강 자료. 패치 때 이 파일만 바꾸면 앱이 다음에 열 때 새 자료를 받아요.
- `docs/stats.json`: 한국 챌린저·그랜드마스터 랭크 게임으로 계산한 메타 통계와 랭킹표. 6시간마다 자동으로 바뀌어요.
- `collector/collect.py`: 라이엇 API로 게임을 모으는 프로그램.
- `.github/workflows/collect.yml`: 위 프로그램을 돌리는 설정. 매시 확인하고, 통계가 6시간 지났을 때만 새로 모아요.
- `data/`: 이미 받은 게임을 기억해 두는 곳. 손대지 않아도 돼요.

## 처음 설정

1. GitHub에서 **공개(Public)** 저장소를 `tft-meta-data` 이름으로 만들고 이 폴더의 파일을 모두 올려요. (완료)
2. 저장소 **Settings › Secrets and variables › Actions › New repository secret** 에서 이름 `RIOT_API_KEY`, 값에 라이엇 개발자 포털에서 받은 키를 넣어요. 키는 여기에만 넣고 파일이나 채팅에는 적지 마세요.
3. 끝이에요. 키를 넣으면 다음 정각 17분 실행에서 자동으로 모으기 시작해요(10~40분). 쓰기 권한은 설정 파일에 들어 있어서 따로 바꿀 필요 없어요. 바로 돌리고 싶으면 **Actions › TFT 자료 모으기 › Run workflow** 를 눌러도 돼요.
4. 앱 1.5.1은 자료 서버가 `rjbcom4263-lgtm` 으로 미리 맞춰져 있어서 설치만 하면 돼요.

## 휴대폰 웹앱 켜기

1. 저장소 **Settings › Pages** 에서 Source 를 **Deploy from a branch**, Branch 를 **main** / **/docs** 로 고르고 저장해요.
2. 1~2분 뒤 `https://<GitHub 아이디>.github.io/tft-meta-data/` 로 열려요.
3. 휴대폰에서 열고 홈 화면에 추가하면 앱처럼 써요. (아이폰: 사파리 공유 › 홈 화면에 추가, 안드로이드: 크롬 ⋮ › 앱 설치)

앱 이름은 `docs/app.js` 맨 위 `APP_NAME`, `docs/index.html` 의 `<title>`, `docs/manifest.webmanifest` 의 `name` 세 곳에서 바꿔요.

## 키

- 개발용 키는 24시간마다 만료돼요. 그러면 수집이 실패하니 개인용 키(Personal API Key)를 신청해 쓰는 게 좋아요.
- 키를 바꿀 때는 위 2번의 비밀 값만 새 키로 바꾸면 돼요.

## 나중에 다른 사람도 쓰게 하려면

라이엇 개발자 포털에서 정식 제품(Production Key) 심사를 받아야 해요. 개인용 키로는 본인만 써야 해요.

TFT 메타 도우미 was created under Riot Games' "Legal Jibber Jabber" policy using assets owned by Riot Games. Riot Games does not endorse or sponsor this project.
