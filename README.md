<div align="center">

# inu-portal-server

인천대학교 학교생활 도우미 **INTIP**의 API 서버입니다.<br />
게시판·채팅·시간표 같은 서비스 기능과, 학교 공지·학식·버스·학사일정 수집을 맡습니다.

![Java](https://img.shields.io/badge/Java_17-007396?style=flat-square&logo=openjdk&logoColor=white)
![Spring Boot](https://img.shields.io/badge/Spring_Boot_3.2-6DB33F?style=flat-square&logo=springboot&logoColor=white)
![MySQL](https://img.shields.io/badge/MySQL-4479A1?style=flat-square&logo=mysql&logoColor=white)
![Redis](https://img.shields.io/badge/Redis-DC382D?style=flat-square&logo=redis&logoColor=white)
![Elasticsearch](https://img.shields.io/badge/Elasticsearch-005571?style=flat-square&logo=elasticsearch&logoColor=white)

</div>

## 아키텍처

<img width="1361" alt="아키텍처" src="https://github.com/user-attachments/assets/73c719d7-5ed9-4e3d-8374-f7ae89e74bbc" />

| 구성 | 사용 |
|---|---|
| 서버 | Spring Boot 3.2, Spring Security + JWT, JPA + QueryDSL, WebSocket(채팅) |
| 저장소 | MySQL(서비스 데이터), 교내 Oracle DB(학교 정보 조회), Redis(캐시·분산 락), Elasticsearch(검색) |
| 수집 | Jsoup, Selenium(동적 페이지), PDFBox, Apache POI |
| 알림 | Firebase Cloud Messaging |
| 운영 | Docker Compose, ShedLock(스케줄 중복 실행 방지), Prometheus, Loki·Alloy·Kibana(로그) |

## 기능

| 분류 | 기능 |
|---|---|
| **회원** | 인천대 포털 계정 연동 로그인, 회원 정보 수정·탈퇴, 내가 쓴 글·댓글·좋아요·스크랩 |
| **게시판** | 글·이미지·댓글·대댓글, 익명, 좋아요·스크랩, 스크랩 폴더, 카테고리별 목록, 일일 정렬 랜덤화, 신고 |
| **검색** | 게시글 전체 검색, 스크랩한 글·폴더 안 검색 |
| **학교 정보** | 학교·학과 공지, 학식(인스타그램 게시물 포함), 학사일정, 개설 강의, 교내 전화번호, 송도 날씨(기상청·천문연 API) |
| **버스** | 학교 주변 버스 도착 정보 수집과 도착 시간 보정 |
| **생활** | 시간표, 일정 투표, 분실물·물품 대여·중고 책, 건의함·청원, 동아리·총학생회 공지 |
| **알림** | 키워드 알림, 관리자 지정 알림, 데일리 브리핑 |
| **AI** | 횃불이 이미지 생성(AI 연구실 연계), AI 에이전트용 도구 노출 |
| **통계** | 일일 로그인·비로그인 사용자 수, API 호출 수 |

## ERD

![ERD](https://github.com/user-attachments/assets/4f6865b2-eb38-4cb5-92fd-0894205c69dd)

## 기술적 고민

- 교내 데이터베이스(Oracle)와 서버 데이터베이스(MySQL) 동시 연결을 위한 설정
- 버전이 계속 바뀌는 Chrome, ChromeDriver 설치를 자동화한 Dockerfile ([글](https://velog.io/@hen715/docker-도커-컨테이너에서의-동적-웹-크롤링을-위한-도커파일))
- 좋아요처럼 정확한 수치가 필요한 데이터에 비관적 락을 걸 때 읽기·쓰기 락 모드의 성능 차이 ([글](https://velog.io/@hen715/낙관적-락의-동시성과-비관적-락의-성능-테스트))
- 검색 성능을 위한 full text search 도입
- 자주 바뀌는 메인 인기글을 유지·선정하는 캐시 전략
- 새 글이 올라오며 페이지가 밀리는 문제를 커서 기반 페이징으로 개선 ([글](https://velog.io/@hen715/SpringBoot-Cursor-방식을-통한-페이징-성능-개선))
- 버스 도착 시간 정확도 분석과 추정 방식 재설계 ([`docs/bus-accuracy`](docs/bus-accuracy))

## AI 에이전트 도구

[챗불이 에이전트(inu-agent-core)](https://github.com/inu-appcenter/inu-agent-core)는 이 서버의 API를 도구로 씁니다. 도구 명세는 서버 코드에서 한 번만 선언하고, 에이전트는 OpenAPI 문서와 MCP 엔드포인트로 읽어 갑니다.

- 각 도구의 명세는 `AgentTool#getDefinition()`이 단일 원본입니다. 라우팅 프롬프트나 설명 문자열을 따로 고치지 않습니다.
- 정적 도구를 추가할 때는 `AgentTool`을 구현해 `@Component`로 등록하고, `AgentToolDefinition`에 이름, 요약, 실제 기능, 호출 예시, 호출하면 안 되는 경우, 파라미터 스키마, 로그인 필요 여부, 조회/변경 구분을 적습니다.
- `@AgentExposed`를 붙인 GET API도 같은 형식의 명세로 자동 등록됩니다.
- 레지스트리가 이 명세로 AI 라우팅 카탈로그와 실행 전 파라미터 검증을 만듭니다. 구현하지 않은 기능은 기능 설명이나 파라미터 enum에 넣지 않습니다.

## 프로젝트 구조

```
src/main/java/kr/inuappcenterportal/inuportal
├── domain       # 기능별 패키지 (post, reply, chat, notice, cafeteria, bus, timeTable, agent …)
│   └── agent    # AI 에이전트 도구 레지스트리, OpenAPI 노출, MCP
└── global       # 설정, 예외, 로깅, 메트릭
infra            # Elasticsearch 이미지, 로그 수집(Alloy) 설정
db               # 수동 데이터, 지난 학기 강의 데이터
```

## 실행

Java 17이 필요합니다. MySQL, Redis, Elasticsearch 접속 정보와 각종 API 키를 설정한 뒤 실행합니다.

```bash
./gradlew bootRun
./gradlew test
```

운영은 GitHub Actions(`cicd-prod.yml`, `cicd-dev.yml`)가 Docker 이미지를 빌드해 배포하고, `compose.yaml`이 앱 서버와 Elasticsearch, 로그 수집 컨테이너를 함께 띄웁니다.

## 관련 저장소

| 저장소 | 역할 |
|---|---|
| [inu-portal-web](https://github.com/inu-appcenter/inu-portal-web) | INTIP 웹 |
| [inu-agent-core](https://github.com/inu-appcenter/inu-agent-core) | 이 서버 API를 도구로 쓰는 AI 에이전트 |

<br />

<div align="center">
  <sub>인천대학교 앱센터 · <a href="https://github.com/inu-appcenter">inu-appcenter</a></sub>
</div>
