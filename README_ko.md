![Create: Hopper Plus](docs/branding/CHP_README_Banner.png)

# Create: Hopper Plus (호퍼 플러스)

Create용 5칸 필터 호퍼입니다.

[English](README.md)


## 갤러리
![호퍼 플러스](docs/gallery/01_Hopper_Plus.png)
*황동과 안산암으로 만든 호퍼. 열린 투입구와 작은 출구로 아이템이 흐르는 방향이 보입니다.*

![5칸 설정](docs/gallery/02_Slot_Controls.png)
*칸마다 끌어오는 양·내보내는 양, 일반 아이템, Create 목록·속성 필터, Filter Plus 필터. 산호색 모서리는 막힌 출력, 금색 자물쇠는 새 아이템을 받지 않는 칸입니다.*

![상태 표시](docs/gallery/03_Status.png)
*초록 창은 아이템이 든 칸을 보여 줍니다. 레드스톤 신호가 들어오면 전송이 멈춥니다.*

![아래·옆 출력](docs/gallery/04_Installation.png)
*아래 출력과 옆 출력은 같은 몸체에 출구 방향만 다릅니다.*

스크린샷은 최종 디자인을 넣은 마인크래프트 화면입니다. 화면의 필터는 선택 애드온 Create: Filter Plus의 것입니다.

## 기능
- 칸 5개마다 필터, 끌어오는 양·내보내는 양(1~64), 잠금을 따로 설정합니다.
- 필터: 일반 아이템, Create 목록·속성 필터, Filter Plus 필터(선택).
- 잠근 칸은 새 아이템을 받지 않고 들어 있던 것은 계속 내보냅니다. 앞이 막힌 칸은 건너뜁니다.
- Create 렌치로 방향을 바꾸고, Create 클립보드로 설정을 복사·붙여넣습니다.
- 레드스톤으로 멈추고, 비교기로 읽고, JEI에서 일반 아이템을 필터 칸에 끌어놓을 수 있습니다.
- 처리량 상한은 8틱에 64개(초당 160개)입니다.
- 옆면 초록 창으로 어느 칸에 아이템이 있는지 보입니다.

## 제작법
황동 판·전자관·황동 판 / 철판·호퍼·철판

## 요구 사항
- 마인크래프트 1.21.1, NeoForge 21.1.266
- Create 6.0.10 (필수)
- Filter Plus, JEI (선택)

## 라이선스
MIT. 코드와 아트(텍스처·모델·GUI·아이콘·갤러리) 모두 해당합니다. [LICENSE](LICENSE) 참고.
Create와 그 에셋은 각 권리자의 것이며 이 모드에 포함되어 있지 않습니다.

## 빌드
```
./gradlew build                      # build/libs/create_hopper_plus-<버전>.jar
./gradlew runGameTestServer          # 자동 시험 (libs/cuf-0.10.7.jar가 있으면 Filter Plus 포함, -PnoCfp로 제외)
xvfb-run -a ./gradlew runClientSmoke -Pjei   # 클라이언트 시험: GUI·렌치·클립보드·JEI 끌어놓기
```
