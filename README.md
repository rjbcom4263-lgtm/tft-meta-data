# tft-meta-data

TFT 메타 도우미 앱이 받아 가는 자료 저장소예요. 지범님 개인용이에요.

- `docs/meta.json`: 덱·시너지·아이템·증강 자료. 패치 때 이 파일만 바꾸면 앱이 다음에 열 때 새 자료를 받아요.
- `docs/stats.json`: 한국 챌린저·그랜드마스터 랭크 게임으로 계산한 메타 통계와 랭킹표. 6시간마다 자동으로 바뀌어요.
- `collector/collect.py`: 라이엇 API로 게임을 모으는 프로그램.
- `.github/workflows/collect.yml`: 위 프로그램을 6시간마다 돌리는 설정.
- `data/`: 이미 받은 게임을 기억해 두는 곳. 손대지 않아도 돼요.

## 처음 설정

1. GitHub에서 **공개(Public)** 저장소를 `tft-meta-data` 이름으로 만들고 이 폴더의 파일을 모두 올려요. (앱이 아이디만으로 자료 주소를 찾기 때문에 이름이 같아야 해요.)
2. 저장소 **Settings › Secrets and variables › Actions › New repository secret** 에서 이름 `RIOT_API_KEY`, 값에 라이엇 개발자 포털에서 받은 키를 넣어요. 키는 여기에만 넣고 파일이나 채팅에는 적지 마세요.
3. **Settings › Actions › General › Workflow permissions** 에서 **Read and write permissions** 를 고르고 저장해요.
4. **Actions** 탭 › **TFT 자료 모으기** › **Run workflow** 로 한 번 돌려요. 10~40분쯤 걸리고, 끝나면 `docs/stats.json` 이 생겨요.
5. 앱 **더보기 › 자료 서버 (GitHub)** 에 GitHub 아이디를 넣고 **저장하고 받기** 를 눌러요.

## 키

- 개발용 키는 24시간마다 만료돼요. 그러면 수집이 실패하니 개인용 키(Personal API Key)를 신청해 쓰는 게 좋아요.
- 키를 바꿀 때는 2번의 비밀 값만 새 키로 바꾸면 돼요.

## 나중에 다른 사람도 쓰게 하려면

라이엇 개발자 포털에서 정식 제품(Production Key) 심사를 받아야 해요. 개인용 키로는 본인만 써야 해요.

TFT 메타 도우미 was created under Riot Games' "Legal Jibber Jabber" policy using assets owned by Riot Games. Riot Games does not endorse or sponsor this project.
