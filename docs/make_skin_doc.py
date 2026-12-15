# -*- coding: utf-8 -*-
"""스킨 시뮬레이션 기술문서 PDF 생성 (reportlab, 내장 한국어 CID 폰트)."""
import os
from reportlab.lib.pagesizes import A4
from reportlab.lib.units import mm
from reportlab.lib import colors
from reportlab.lib.styles import getSampleStyleSheet, ParagraphStyle
from reportlab.pdfbase import pdfmetrics
from reportlab.pdfbase.cidfonts import UnicodeCIDFont
from reportlab.platypus import (
    SimpleDocTemplate, Paragraph, Spacer, Table, TableStyle, PageBreak,
    HRFlowable, ListFlowable, ListItem,
)

# 한국어 내장 CID 폰트 (외부 파일 불필요)
pdfmetrics.registerFont(UnicodeCIDFont("HYSMyeongJo-Medium"))   # 본문(명조)
pdfmetrics.registerFont(UnicodeCIDFont("HYGothic-Medium"))      # 제목(고딕)
BODY = "HYSMyeongJo-Medium"
HEAD = "HYGothic-Medium"

NAVY = colors.HexColor("#1f3a5f")
BLUE = colors.HexColor("#2d6cdf")
LIGHT = colors.HexColor("#eef3fb")
GREY = colors.HexColor("#666666")
MONO = "Courier"

styles = getSampleStyleSheet()
S = {}
S["title"] = ParagraphStyle("title", fontName=HEAD, fontSize=24, leading=30,
                            textColor=NAVY, spaceAfter=6)
S["subtitle"] = ParagraphStyle("subtitle", fontName=BODY, fontSize=11, leading=16,
                               textColor=GREY, spaceAfter=4)
S["h1"] = ParagraphStyle("h1", fontName=HEAD, fontSize=16, leading=22, textColor=NAVY,
                         spaceBefore=16, spaceAfter=8)
S["h2"] = ParagraphStyle("h2", fontName=HEAD, fontSize=12.5, leading=18, textColor=BLUE,
                         spaceBefore=10, spaceAfter=5)
S["body"] = ParagraphStyle("body", fontName=BODY, fontSize=10, leading=16,
                           spaceAfter=5, alignment=0)
S["bullet"] = ParagraphStyle("bullet", fontName=BODY, fontSize=10, leading=15,
                             leftIndent=6, spaceAfter=2)
S["code"] = ParagraphStyle("code", fontName=MONO, fontSize=8.5, leading=12,
                           backColor=colors.HexColor("#f4f4f4"), textColor=colors.HexColor("#202020"),
                           borderPadding=6, spaceBefore=3, spaceAfter=8, leftIndent=2)
S["cap"] = ParagraphStyle("cap", fontName=BODY, fontSize=8.5, leading=12, textColor=GREY,
                          spaceAfter=8)
S["cell"] = ParagraphStyle("cell", fontName=BODY, fontSize=8.8, leading=12)
S["cellh"] = ParagraphStyle("cellh", fontName=HEAD, fontSize=9, leading=12,
                            textColor=colors.white)
S["cellc"] = ParagraphStyle("cellc", fontName=MONO, fontSize=8, leading=11)


def P(t, s="body"):
    return Paragraph(t, S[s])


def bullets(items, style="bullet"):
    return ListFlowable(
        [ListItem(Paragraph(t, S[style]), leftIndent=14, value="•") for t in items],
        bulletType="bullet", start="•", leftIndent=10,
    )


def table(data, col_widths, header=True):
    body_rows = []
    for ri, row in enumerate(data):
        cells = []
        for c in row:
            if ri == 0 and header:
                cells.append(Paragraph(c, S["cellh"]))
            else:
                st = "cellc" if (c.startswith("`") and c.endswith("`")) else "cell"
                cells.append(Paragraph(c.strip("`"), S[st]))
        body_rows.append(cells)
    t = Table(body_rows, colWidths=col_widths, repeatRows=1 if header else 0)
    ts = [
        ("VALIGN", (0, 0), (-1, -1), "MIDDLE"),
        ("LEFTPADDING", (0, 0), (-1, -1), 6),
        ("RIGHTPADDING", (0, 0), (-1, -1), 6),
        ("TOPPADDING", (0, 0), (-1, -1), 4),
        ("BOTTOMPADDING", (0, 0), (-1, -1), 4),
        ("GRID", (0, 0), (-1, -1), 0.5, colors.HexColor("#cdd6e5")),
    ]
    if header:
        ts += [
            ("BACKGROUND", (0, 0), (-1, 0), NAVY),
            ("ROWBACKGROUNDS", (0, 1), (-1, -1), [colors.white, LIGHT]),
        ]
    else:
        ts += [("ROWBACKGROUNDS", (0, 0), (-1, -1), [colors.white, LIGHT])]
    t.setStyle(TableStyle(ts))
    return t


def hr():
    return HRFlowable(width="100%", thickness=0.8, color=colors.HexColor("#cdd6e5"),
                      spaceBefore=6, spaceAfter=6)


story = []
W = A4[0] - 36 * mm  # 사용 가능한 가로 폭

# ───────────────────────── 표지 ─────────────────────────
story += [
    Spacer(1, 40 * mm),
    P("AI 피부 시뮬레이션 엔진", "title"),
    P("기술 구현 문서 — 피부 6종 시뮬레이션 / 노화·완화 파이프라인", "subtitle"),
    Spacer(1, 6),
    hr(),
    Spacer(1, 4),
    P("애플리케이션 패키지 : <b>com.example.prototypemodel</b>", "subtitle"),
    P("문서 버전 : 1.0  ·  작성일 : 2026-06-30", "subtitle"),
    P("대상 모듈 : 안드로이드 온디바이스 (Kotlin / PyTorch Mobile / MediaPipe / LiteRT)", "subtitle"),
    Spacer(1, 80 * mm),
    P("본 문서는 피부 시뮬레이션 6종(모공·여드름, 수분·탄력, 멜라닌, 피지, 민감성, 주름)의 "
      "알고리즘 구현 원리와 전체 처리 파이프라인, 그리고 빌드 환경 및 의존성 버전을 정리한다.", "cap"),
    PageBreak(),
]

# ───────────────────────── 1. 개요 ─────────────────────────
story += [
    P("1. 시스템 개요", "h1"),
    P("본 엔진은 사용자의 셀피 한 장으로부터 (1) 미래 노화 얼굴과 (2) 피부 트러블/완화 결과를 "
      "온디바이스에서 생성한다. 처리는 크게 <b>딥러닝 추론</b>과 <b>절차적(procedural) 영상처리</b> "
      "두 축으로 구성된다.", "body"),
    bullets([
        "<b>딥러닝 추론</b> — 얼굴 정렬(MediaPipe FaceLandmarker), 노화 변환(SAM 계열 PyTorch 모델), "
        "블라인드 얼굴 복원(CodeFormer), 배경 세그멘테이션(LiteRT/MediaPipe ImageSegmenter).",
        "<b>절차적 영상처리</b> — 모델 없이 순수 Kotlin으로 구현된 피부 트러블 6종. "
        "Lab/HSV 색공간 연산과 랜드마크 기반 영역 마스크를 사용한다.",
    ]),
    P("피부 시뮬레이션은 두 계열로 나뉜다.", "body"),
    table([
        ["계열", "구성", "구현 방식", "적용 시점"],
        ["노화 계열 (aging family)", "주름(Wrinkle)", "SAM 노화 모델 재추론(+나이)", "베이스 노화 위에 추가 나이"],
        ["색상·텍스처 계열", "모공·여드름, 멜라닌,\n피지, 민감성, 수분·탄력",
         "절차적 Kotlin (Lab/HSV)", "베이스 노화 얼굴 위에 합성"],
    ], [38 * mm, 42 * mm, 48 * mm, W - 128 * mm]),
    P("※ 수분·탄력(Moisture)은 원래 핸드오버 명세에서 노화 +15로 모델링되었으나, 단순히 약간 늙은 "
      "얼굴로 보여 주름과 구분되지 않아 <b>절차적 방식으로 재구현</b>되었다. 따라서 노화 계열에는 "
      "주름만 남는다.", "cap"),
]

# ───────────────────────── 2. 전체 파이프라인 ─────────────────────────
story += [
    P("2. 전체 처리 파이프라인", "h1"),
    P("화면 흐름 : 시작(Main) → 얼굴 촬영(FaceCapture) → 스킨 옵션(현재 나이 입력 + 트러블 1종 선택) "
      "→ 분석 결과(원본 / 노화 / 노화+완화 3분할).", "body"),
    P("2.1 코어 추론 파이프라인", "h2"),
    P("결과 화면(AnalysisResultActivity)의 startAgingPipeline 이 다음 순서로 동작한다. "
      "노화는 <b>한 번만</b> 수행하고 좌·우 슬롯이 같은 노화 얼굴을 공유하므로, 두 결과의 차이는 "
      "오직 트러블/완화 처리뿐이다.", "body"),
    Paragraph(
        "원본 사진<br/>"
        "&nbsp;&nbsp;│<br/>"
        "&nbsp;&nbsp;├─ ① 얼굴 정렬 (FaceAligner.align, FFHQ 256, MediaPipe 478점)<br/>"
        "&nbsp;&nbsp;│<br/>"
        "&nbsp;&nbsp;├─ ② 베이스 노화 1회  SkinSimulator.ageBase → SAM( 현재나이 + 5 )<br/>"
        "&nbsp;&nbsp;│&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;│<br/>"
        "&nbsp;&nbsp;│&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;├─ (좌) 노화 슬롯 ────────────────────────────┐<br/>"
        "&nbsp;&nbsp;│&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;│&nbsp;&nbsp;&nbsp;&nbsp;Moisture 선택: baseAged 그대로<br/>"
        "&nbsp;&nbsp;│&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;│&nbsp;&nbsp;&nbsp;&nbsp;그 외 트러블: applyTrouble(baseAged, type)<br/>"
        "&nbsp;&nbsp;│&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;│&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;· 노화계열(주름): SAM 재추론(+delta)<br/>"
        "&nbsp;&nbsp;│&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;│&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;· 색/텍스처: 톤매칭 후 절차적 합성<br/>"
        "&nbsp;&nbsp;│&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;│<br/>"
        "&nbsp;&nbsp;│&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;└─ (우) 완화 슬롯 ────────────────────────────┤<br/>"
        "&nbsp;&nbsp;│&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;moisturize(baseAged) → CodeFormer 복원<br/>"
        "&nbsp;&nbsp;│&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;(노화 + 수분 알고리즘 + 완화모델)<br/>"
        "&nbsp;&nbsp;│<br/>"
        "&nbsp;&nbsp;└─ ③ pasteBack — 정렬얼굴을 원본 사진에 역합성 + 배경 흰색 세그멘테이션<br/>"
        "&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;→ 원본 / 노화 / 노화+완화 3-up 결과",
        S["code"]),
    P("2.2 단계별 모듈 매핑", "h2"),
    table([
        ["단계", "클래스 / 메서드", "역할"],
        ["얼굴 정렬", "`FaceAligner.align / detectLandmarksPx`",
         "MediaPipe 478점 → FFHQ 256 정렬 사각 추출"],
        ["노화 변환", "`SkinSimulator.ageBase / AgingModelHandler`",
         "SAM PyTorch 모델로 현재나이+5 노화"],
        ["트러블 합성", "`SkinSimulator.applyTrouble / SkinFeature`",
         "노화/색·텍스처 계열 분기 적용"],
        ["수분 완화", "`SkinSimulator.moisturize / MoistureFeature`",
         "수분·탄력(dewy) 절차적 적용"],
        ["얼굴 복원", "`CodeFormerRestorer.restore`",
         "512 정렬얼굴 잡티/홍조 제거·매끈화(신원 유지)"],
        ["영역 마스크", "`LandmarkMasks`",
         "skin/cheek/T-zone/jaw/hotspot 마스크 생성"],
        ["역합성", "`FaceAligner.pasteBack`",
         "정렬얼굴을 원본에 되붙이고 배경 처리"],
    ], [26 * mm, 70 * mm, W - 96 * mm]),
    P("색/텍스처 계열은 톤매칭된 +5 베이스 위에서 동작하고, pasteBack 시 색 매칭을 생략(colorRef=null)"
      "하여 입힌 색조가 상쇄되지 않게 한다. 완화 슬롯은 CodeFormer 미탑재/실패 시 수분 적용본"
      "(moisturized)으로 폴백한다.", "cap"),
    PageBreak(),
]

# ───────────────────────── 3. 공통 기반 ─────────────────────────
story += [
    P("3. 절차적 피부 처리 공통 기반", "h1"),
    P("모든 절차적 피부 피처(SkinFeature)는 공통 전처리(prepare)를 거친다.", "body"),
    bullets([
        "<b>랜드마크 검출</b> — MediaPipe FaceMesh 478점(FaceAligner.detectLandmarksPx). "
        "실패 시 입력 비트맵을 그대로 반환(무처리).",
        "<b>플레인 분리</b> — 픽셀을 R/G/B FloatArray(Planar)로 분리.",
        "<b>영역 마스크</b> — 랜드마크 기반으로 skin·cheek·T-zone·jaw·hotspot 마스크 생성(0~1 float).",
    ]),
    P("3.1 영역 마스크 (LandmarkMasks)", "h2"),
    table([
        ["마스크", "생성 방식", "용도"],
        ["skin", "얼굴 윤곽 다각형 − (눈/입/눈썹) + Lab-L 색 보정", "피부 전역 게이팅"],
        ["cheek", "양 볼 소프트 타원 2개", "멜라닌·민감성·여드름 가중"],
        ["T-zone", "이마+콧대+턱 밴드 타원", "피지·모공 가중"],
        ["jaw", "입 아래 하관 타원 1개", "여드름 군집 영역"],
        ["hotspot", "양 볼+코끝 소형 원", "민감성 홍조 핫스팟"],
    ], [24 * mm, W - 78 * mm, 54 * mm]),
    P("skin 마스크는 기하학적 마스크에 Lab-L 채널의 중앙값/표준편차 소프트 임계(머리카락·그림자 제거)를 "
      "곱해 정교화한다.", "cap"),
    P("3.2 색공간 사용 원칙", "h2"),
    bullets([
        "<b>Lab</b> — 색소·병변 표현(멜라닌, 여드름 병변, 민감성 보정). L=명도, a=적−녹, b=황−청.",
        "<b>HSV</b> — 밝기/채도/색상 조정(피지, 민감성 플러시, 수분 톤).",
        "<b>RGB + Gaussian blur</b> — 텍스처/스무딩/하이라이트(모공, sheen, 스무딩).",
    ]),
]

# ───────────────────────── 4. Pore & Acne ─────────────────────────
story += [
    P("4. 모공 & 여드름 (Pore &amp; Acne)", "h1"),
    P("파일 : PoreAcneFeature.kt · 파라미터 : SEED=42, NUM_ACNE=46, MIN_DIST_PX=11, "
      "PORE_STRENGTH=0.62, CLUSTER_PROB=0.40", "cap"),
    P("‘모공 노이즈 + 4종 병변을 확률맵 기반으로 분포’시키는 방식. 고정 빨간 점을 찍지 않고 "
      "국소 피부톤에 묶인 어두움으로 표현하는 것이 핵심.", "body"),
    P("4.1 모공 노이즈 (addPoreNoise)", "h2"),
    bullets([
        "<b>2-옥타브 노이즈</b> 합성: 미세(σ=0.7, 핀포인트 모공) + 거친(σ=1.7, 얼룩 결).",
        "<b>어둡게만</b> 적용 — 노이즈 음수값만 사용(파임/음영 표현), 밝아지는 방향 폐기.",
        "밀도 = skin × (0.55 + 0.7·T-zone) → 피지 많은 T존에서 모공이 더 진하게.",
    ]),
    P("4.2 병변 위치 분포 (samplePositions)", "h2"),
    bullets([
        "확률맵 = skin × (0.10 + 0.85·cheek + 0.55·jaw + 0.10·T-zone) → 볼·턱선 집중.",
        "CDF + 가중 무작위 추출(이진탐색)로 위치 선택.",
        "Poisson-disk 유사 간격 제약(11px 미만 거부)으로 뭉침 방지.",
        "40% 확률 클러스터링 — 기존 병변 앵커 8~18px 반경 내 배치(실제 군집 모사).",
        "SEED=42 고정 → 동일 얼굴 동일 분포(재현성 보장).",
    ]),
    P("4.3 병변 합성 (addLesion, Lab)", "h2"),
    P("4종을 풀(pool) 비율로 가중 추출 : 구진 34 / 색소침착 42 / 농포 8 / 잡티 16 "
      "(갈색 색소침착 비중 최대).", "body"),
    table([
        ["종류", "의미", "코어 어둡기", "붉은기 a", "갈색 b", "특징"],
        ["papule", "구진(염증)", "0.16~0.24", "10~15", "7~11", "가장 진함"],
        ["pustule", "농포", "0.12~0.18", "10~15", "6~10", "밝은 sebum head"],
        ["PIH", "염증후색소침착", "0.12~0.18", "4~7", "12~18", "갈색 우세"],
        ["spot", "잡티", "0.07~0.12", "6~10", "5~9", "작고 옅음"],
    ], [22 * mm, 30 * mm, 24 * mm, 20 * mm, 18 * mm, W - 114 * mm]),
    bullets([
        "코어 L을 <b>곱셈식으로 어둡게</b>(L − L·coreDark·inten) → 병변이 실제 피부톤에 종속, 자연스러움.",
        "a(붉은기)·b(갈색)는 소량만 가산 → 톤 위에 뜨는 ‘스티커’가 아닌 같은 색 계열 트러블.",
        "<b>이중 가우시안</b>: 좁은 코어 + 넓은 헤일로(0.45×), skin 마스크로 게이팅.",
        "농포만 코어에 밝은 sebum head(L+22, b+10) 소량 — 네온 흰점 아님.",
    ]),
    PageBreak(),
]

# ───────────────────────── 5. Moisture ─────────────────────────
story += [
    P("5. 수분 &amp; 탄력 (Moisture)", "h1"),
    P("파일 : MoistureFeature.kt · 파라미터 : SMOOTH=0.45, GLOW=0.55", "cap"),
    P("트러블이 아니라 ‘수분감 있는 건강한 피부(dewy)’라는 <b>긍정적 완화 결과</b>를 만드는 기능. "
      "완화 슬롯에서 CodeFormer 복원 직전에 적용된다. 3단계로 합성한다.", "body"),
    P("5.1 스무딩 (건조 미세결 제거)", "h2"),
    bullets([
        "원본을 σ=3.2 가우시안 블러한 사본을 skin × 0.45 비율로 블렌딩.",
        "건조·거친 미세 텍스처를 메워 plump(통통)한 피부 표현.",
    ]),
    P("5.2 밝기 + 따뜻함 리프트 (HSV)", "h2"),
    bullets([
        "V(명도) += 18 × GLOW × skin → 화사함.",
        "S(채도) ×= (1 + 0.06 × GLOW × skin) → 살짝 혈색/생기.",
    ]),
    P("5.3 Dewy sheen (촉촉한 윤기)", "h2"),
    bullets([
        "skin 내 luminance를 최댓값 정규화 후 제곱(t²)으로 가장 밝은 부위에 가중.",
        "σ=4 블러로 부드러운 광택 영역 생성.",
        "강도 sheen × skin × 0.26 × GLOW 로 흰색(255/252/248)쪽 리프트 → 이마·콧대 윤광.",
    ]),
]

# ───────────────────────── 6. Melanin ─────────────────────────
story += [
    P("6. 멜라닌 (Melanin)", "h1"),
    P("파일 : MelaninFeature.kt · 파라미터 : STRENGTH=0.55", "cap"),
    P("피부 영역 전반의 색소 침착 부스트. Lab에서 L을 낮추고 a·b를 올려 갈색조를 더한다.", "body"),
    bullets([
        "L −= 35 × 0.55 × mask (명도 감소).",
        "a += 6 × 0.55 × mask (붉은기), b += 14 × 0.55 × mask (황·갈색).",
        "마스크 내부에서만 블렌딩(img·(1−m) + out·m) → 경계 자연스러움.",
    ]),
]

# ───────────────────────── 7. Sebum ─────────────────────────
story += [
    P("7. 피지 (Sebum)", "h1"),
    P("파일 : SebumFeature.kt · 파라미터 : SMOOTH_STRENGTH=0.55, SPECULAR_STRENGTH=0.60", "cap"),
    P("T존 번들거림(유분기) 표현. 스무딩 + 휘도 부스트 + 정반사 하이라이트 + 약한 채도 저하.", "body"),
    bullets([
        "① 스무딩 — σ=3 블러를 T존에 블렌딩(양방향 필터 근사).",
        "② 휘도 인지 부스트 — 밝을수록 강하게(boost = 1 + 0.55·SPEC·lum²·T-zone).",
        "③ 정반사 점 — T존 상위 ~10% 밝은 화소를 흰색(255/250/240)쪽으로 끌어올림(σ=1.4 블러).",
        "④ 약한 채도 저하 — S ×= (1 − 0.10·T-zone·SPEC) (유분 번들거림 표현).",
    ]),
]

# ───────────────────────── 8. Sensitivity ─────────────────────────
story += [
    P("8. 민감성 (Sensitivity)", "h1"),
    P("파일 : SensitivityFeature.kt · 파라미터 : SEED=11, STRENGTH=0.55", "cap"),
    P("볼 중심의 홍조/플러시 표현. 유기적(organic) 마스크 위에 HSV 색상·채도 시프트 + Lab a 가산.", "body"),
    bullets([
        "<b>유기적 마스크</b> — base(0.85·cheek + 0.15·skin)에 4-옥타브 밸류 노이즈를 곱해 "
        "불규칙한 홍조 얼룩 생성, hotspot(0.55×) 합성 후 σ=3 블러.",
        "<b>HSV</b> — 색상 −4°(붉은쪽), 채도 +55%, 명도 +3 (플러시).",
        "<b>Lab</b> — a += 7 × 0.55 × mask (적색 방향 보정).",
    ]),
]

# ───────────────────────── 9. Wrinkle ─────────────────────────
story += [
    P("9. 주름 (Wrinkle) — 노화 계열", "h1"),
    P("유일한 노화 계열 트러블. 절차적 합성이 아니라 SAM 노화 모델을 추가 나이로 <b>재추론</b>한다.", "body"),
    bullets([
        "목표 나이 = 현재나이 + BASE_DELTA(5) + agingDelta(15) → 베이스 대비 +15년 추가.",
        "모델이 목표나이 입력을 받으면 ageAt(target), 아니면 고정 age() 사용.",
        "색/텍스처 계열과 달리 톤매칭·절차적 합성 단계 없음.",
    ]),
    PageBreak(),
]

# ───────────────────────── 10. 빌드 환경 / 버전 ─────────────────────────
story += [
    P("10. 빌드 환경 및 의존성 버전", "h1"),
    P("10.1 Android 빌드 구성", "h2"),
    table([
        ["항목", "값"],
        ["Application ID", "com.example.prototypemodel"],
        ["compileSdk", "36 (minor API level 1)"],
        ["minSdk", "24 (Android 7.0 Nougat)"],
        ["targetSdk", "36 (Android 16)"],
        ["versionCode / versionName", "1 / 1.0"],
        ["Java 호환성", "Source/Target 17"],
        ["Android Gradle Plugin (AGP)", "9.1.1"],
        ["Kotlin", "2.2.10"],
        ["Jetpack Compose BOM", "2024.09.00"],
        ["빌드 플레이버", "v1~v4 (agingModel dimension, 노화 모델별)"],
    ], [60 * mm, W - 60 * mm]),
    P("빌드 플레이버 v1=sam_aging_multi(목표나이 입력형), v2=cpu_fp32(+10), v3=+0.5, v4=+5. "
      "현재 파이프라인은 목표나이 입력형 v1 기준.", "cap"),
    P("10.2 핵심 라이브러리 버전", "h2"),
    table([
        ["라이브러리", "그룹 / 아티팩트", "버전"],
        ["PyTorch Mobile (Lite)", "org.pytorch:pytorch_android_lite", "2.1.0"],
        ["PyTorch TorchVision (Lite)", "org.pytorch:pytorch_android_torchvision_lite", "2.1.0"],
        ["MediaPipe Tasks Vision", "com.google.mediapipe:tasks-vision", "0.10.21"],
        ["LiteRT", "com.google.ai.edge.litert:litert", "1.0.1"],
        ["LiteRT GPU", "com.google.ai.edge.litert:litert-gpu", "1.0.1"],
        ["CameraX (core/camera2/lifecycle/view)", "androidx.camera:*", "1.6.0"],
        ["ExifInterface", "androidx.exifinterface", "1.3.7"],
        ["Kotlin Coroutines (android/play-services)", "org.jetbrains.kotlinx:*", "1.8.1"],
        ["AndroidX Core KTX", "androidx.core:core-ktx", "1.18.0"],
        ["Lifecycle Runtime KTX", "androidx.lifecycle", "2.10.0"],
        ["Activity Compose", "androidx.activity:activity-compose", "1.13.0"],
        ["Compose Material3", "androidx.compose.material3:material3", "(BOM)"],
        ["ConstraintLayout", "androidx.constraintlayout", "2.2.1"],
        ["AppCompat", "androidx.appcompat", "1.7.1"],
    ], [54 * mm, W - 84 * mm, 30 * mm]),
    P("10.3 온디바이스 모델 자산 (app/src/main/assets)", "h2"),
    table([
        ["모델 파일", "용도"],
        ["sam_aging_multi.ptl", "SAM 노화 변환(목표나이 2-입력, PyTorch Lite)"],
        ["codeformer_app_fp16.ptl", "CodeFormer 블라인드 얼굴 복원(512, 완화 슬롯)"],
        ["selfie_multiclass_256x256.tflite", "셀피 멀티클래스 세그멘테이션(배경 분리)"],
        ["yolo_face_100m_float16.tflite", "얼굴 검출(YOLO)"],
        ["yolov8n_float16.tflite", "범용 객체 검출(YOLOv8n)"],
        ["skin_trouble_classifier_float16.tflite", "피부 트러블 분류"],
    ], [70 * mm, W - 70 * mm]),
    P("주의 : PyTorch Android Lite 2.1.0은 Java 측에서 float32 텐서만 지원(half 미지원)하므로, "
      "_fp16 모델도 입출력은 float32로 처리한다.", "cap"),
]

# ───────────────────────── 11. 요약 비교 ─────────────────────────
story += [
    P("11. 피처 요약 비교", "h1"),
    table([
        ["피처", "계열", "색공간", "방향성", "무작위성", "핵심 마스크"],
        ["모공·여드름", "절차적", "Lab/RGB", "어둡게(파임/색소)", "SEED 고정", "skin/cheek/jaw/T-zone"],
        ["수분·탄력", "절차적", "HSV/RGB", "밝게(윤기)", "없음(결정적)", "skin + luminance"],
        ["멜라닌", "절차적", "Lab", "어둡게(갈색)", "없음", "skin"],
        ["피지", "절차적", "HSV/RGB", "밝게(번들)", "없음", "T-zone"],
        ["민감성", "절차적", "HSV/Lab", "붉게(홍조)", "SEED 고정", "cheek/hotspot"],
        ["주름", "노화(모델)", "—", "SAM 재추론", "모델", "—"],
    ], [24 * mm, 22 * mm, 22 * mm, 30 * mm, 24 * mm, W - 122 * mm]),
    Spacer(1, 10),
    hr(),
    P("ⓘ 본 문서의 수치/파라미터는 구현 코드(app/src/main/java/.../skin/) 기준이며, 튜닝에 따라 "
      "변경될 수 있다.", "cap"),
]

out = os.path.join(os.path.dirname(os.path.abspath(__file__)),
                   "skin_simulation_tech_doc.pdf")
doc = SimpleDocTemplate(out, pagesize=A4,
                        leftMargin=18 * mm, rightMargin=18 * mm,
                        topMargin=18 * mm, bottomMargin=18 * mm,
                        title="AI 피부 시뮬레이션 엔진 기술문서",
                        author="prototypemodel")


def footer(canvas, doc):
    canvas.saveState()
    canvas.setFont(BODY, 8)
    canvas.setFillColor(GREY)
    canvas.drawString(18 * mm, 10 * mm, "AI 피부 시뮬레이션 엔진 — 기술 구현 문서")
    canvas.drawRightString(A4[0] - 18 * mm, 10 * mm, "p. %d" % doc.page)
    canvas.restoreState()


doc.build(story, onFirstPage=footer, onLaterPages=footer)
print("WROTE", out)
