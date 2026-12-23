# 🚪 실내 대피 경로

[![Verify](https://github.com/duduri97/indoor-evacuation-router/actions/workflows/verify.yml/badge.svg)](https://github.com/duduri97/indoor-evacuation-router/actions/workflows/verify.yml)

불이 난 곳을 지정하면 3층 건물의 **모든 지점에서 나가는 길**을 다시 계산하고, 유도등 방향과 전광판 이미지까지 바꿉니다.

**[▶ 데모 열기](https://duduri97.github.io/indoor-evacuation-router/?from=github)**

![2층 가운데가 막혀 3층으로 돌아 나오는 경로](docs/preview.png)

> 건물은 코드로 만든 가상 데이터입니다. 실제 대피 안내에는 쓸 수 없습니다.

## 어떻게 풀었나

| 문제 | 방법 |
| --- | --- |
| 출발 지점과 출구가 여러 개 | 모든 출구에서 거꾸로 다익스트라를 **한 번** 돌려 모든 지점의 다음 걸음을 구함 |
| 구간 수가 적다고 가까운 길은 아님 | 실제 길이(mm)로 계산. 데모에서 두 기준의 차이를 바로 비교 |
| 위험 구역 안에도 사람이 있음 | 들어가는 길만 막고, 안에서 나오는 길은 남김 |
| 두 사람이 동시에 위험 구역을 수정 | 번호(revision)가 다르면 `409`와 최신 상태를 돌려줌 |
| 유도등 하나가 늦으면 나머지도 늦음 | 가상 스레드로 동시에 전송. 응답이 없으면 5초마다 다시 보내고, 늦게 도착한 옛 신호는 무시 |
| 같은 경로라도 보는 방향에 따라 좌우가 다름 | 읽는 사람 기준으로 화살표를 정하고, 전광판 지도도 그 방향으로 돌림 |

![서버가 그린 전광판](docs/board.png)

## 측정

모든 지점의 경로를 구하는 세 방식을 비교했습니다. 오른쪽은 같은 건물 10개를 이은 경우입니다.

| 방식 | 지점 169 × 출구 4 | 지점 1,690 × 출구 40 |
| --- | --- | --- |
| 출발지와 출구 쌍마다 A\* | 1.4 ms | 약 1,480 ms |
| 출발지마다 다익스트라, 첫 출구에서 멈춤 | 0.13 ms | 약 3.3 ms |
| **모든 출구에서 거꾸로 한 번** (사용한 방식) | **0.007 ms** | **약 0.06 ms** |

가장 큰 차이는 출구마다 따로 찾지 않는 데서 나옵니다. 건물 하나만 보면 세 방식 모두 충분히 빠릅니다.

| 그 밖의 항목 | 결과 |
| --- | --- |
| 유도등 24개 갱신 (한 개 응답을 40 ms로 흉내) | 48 ms |
| 전광판 PNG 1280×720 | 처음 43 ms, 다시 요청 3 ms |

Ryzen 7 260, Java 21에서 잰 서버 쪽 시간의 중앙값입니다. 경로 계산 시간은 다시 잴 때마다 두 배 가까이 달라지기도 했습니다.
경로 비교는 `./mvnw test -Dtest=RouterBenchmark -DargLine="-Dbenchmark=true"`로 다시 잴 수 있습니다.

## 실행

브라우저 데모만 볼 때는 서버가 필요 없습니다.

```bash
cd web
npm ci
npm run dev                 # http://localhost:5175
```

서버와 함께 볼 때는 터미널을 두 개 씁니다. DB는 없어도 됩니다.

```bash
cd server
./mvnw spring-boot:run      # http://localhost:8083
```

```bash
cd web
npm run dev:server          # 전광판을 서버가 그린 PNG로 표시
```

PostGIS 모드는 `EVAC_DB_PASSWORD`를 정하고 `docker compose up -d` 뒤에 `./mvnw spring-boot:run -Dspring-boot.run.profiles=postgis`로 켭니다.

## API

| 요청 | 내용 |
| --- | --- |
| `GET /api/plan` | 모든 지점의 거리·다음 지점, 유도등 방향 |
| `GET /api/routes?from=F2:N1@centre` | 한 지점의 경로 |
| `PUT /api/hazards` | 위험 구역 교체 (`expectedRevision` 필요) |
| `GET /api/signs` | 유도등이 실제로 받은 신호와 최신 여부 |
| `GET /api/boards/F1-CS-1.png` | 전광판 이미지 |
| `GET /api/spaces/at?floor=F2&easting=74030&northing=400018` | 감지기 좌표(EPSG:5186)가 속한 공간 |

## 한계

- 사람이 몰려 느려지는 상황은 계산하지 않습니다. 거리만 봅니다.
- 유도등은 흉내 낸 장치입니다. 실제 장치는 연결해 보지 않았습니다.
- 로그인이 없어 서버는 기본으로 이 컴퓨터에서만 접속됩니다.
- DB 없는 모드는 다시 켜면 위험 구역이 모두 지워집니다.
- 전광판 글자는 서버에 한글 글꼴이 있어야 나옵니다.

## 테스트

`data/expected-plans.json`은 두 구현과 따로 만든 계산(벨먼-포드)의 답입니다. Java와 TypeScript가 같은 파일로 검사받습니다.

```bash
cd server && ./mvnw test
cd web && npm test
```

`Java 21` · `Spring Boot` · `PostGIS` · `Three.js` · `TypeScript` · MIT License
