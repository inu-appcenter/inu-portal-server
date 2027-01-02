-- =====================================================================
-- grade_record 비어 있는 이수영역 백필 (#639)   (MySQL 8 / inu_portal, inu_portal_dev)
--
-- [문제]
--   포털 성적은 이수영역을 코드로만 준다. 웹이 이름을 못 정한 과목은 isu_fld_name 이 비어 저장돼
--   교양필수 과목이 핵심교양에 집계되지 않는다.
--
-- [규칙] PUT /api/grades 의 IsuFieldLookup 과 동일
--   - 대상: isu_fld_name 이 비었거나 웹의 묶음 이름 'INU핵심교양' 인 행
--   - 같은 학기 개설강의 중 학수번호 앞 7자리가 같고, isu_name 이 있으면 isu_name_raw 도 같은 행만 사용
--   - 이수영역이 한 가지로 정해질 때만 채운다. isu_name 은 바꾸지 않는다.
--
-- [실행]
--   - 서버 배포 후 실행한다. 먼저 실행하면 배포 전까지 저장된 성적이 다시 비어 들어온다.
--   - STEP 1 이 만든 표로 대상을 눈으로 확인한 뒤 STEP 2 를 실행한다.
--   - 다시 실행하려면 STEP 1 의 표 이름을 바꾼다. 이미 채운 행은 대상에서 빠진다.
--
-- [비어 있는 채로 남는 값(정상)]
--   - 2020학년도 이전 학기(개설강의 없음), 학수번호가 없는 직접 입력 과목
--   - isu_name 이 개설강의와 다른 행 (예: 2026-11-29 이전 웹이 이수구분을 잘못 적은 성적).
--     포털에서 성적을 다시 가져와야 한다.
-- =====================================================================


-- ===================== STEP 0 : 현황 =====================

SELECT s.academic_year, g.isu_name, COUNT(*) AS empty_count
FROM grade_record g
JOIN semester s ON s.semester_id = g.semester_id
WHERE g.isu_fld_name IS NULL OR TRIM(g.isu_fld_name) IN ('', 'INU핵심교양')
GROUP BY s.academic_year, g.isu_name
ORDER BY s.academic_year, g.isu_name;


-- ===================== STEP 1 : 바꿀 값 계산 (성적은 바꾸지 않음) =====================

-- 되돌릴 때 쓰는 이전 값도 함께 남긴다.
CREATE TABLE grade_record_isu_field_backfill_639 (
    grade_record_id  BIGINT       NOT NULL PRIMARY KEY,
    old_isu_fld_name VARCHAR(255) NULL,
    new_isu_fld_name VARCHAR(255) NOT NULL
);

INSERT INTO grade_record_isu_field_backfill_639 (grade_record_id, old_isu_fld_name, new_isu_fld_name)
SELECT g.grade_record_id, MAX(g.isu_fld_name), MAX(TRIM(co.isu_fld_name_raw))
FROM grade_record g
JOIN course_offering co
  ON co.semester_id = g.semester_id
 AND LEFT(co.subject_number, 7) = LEFT(TRIM(g.course_code), 7)
 AND (g.isu_name IS NULL OR TRIM(g.isu_name) = '' OR TRIM(co.isu_name_raw) = TRIM(g.isu_name))
WHERE (g.isu_fld_name IS NULL OR TRIM(g.isu_fld_name) IN ('', 'INU핵심교양'))
  AND CHAR_LENGTH(TRIM(g.course_code)) >= 7
  AND TRIM(co.isu_fld_name_raw) <> ''
GROUP BY g.grade_record_id
HAVING COUNT(DISTINCT TRIM(co.isu_fld_name_raw)) = 1;

SELECT g.isu_name, b.old_isu_fld_name, b.new_isu_fld_name, COUNT(*) AS target_count
FROM grade_record_isu_field_backfill_639 b
JOIN grade_record g ON g.grade_record_id = b.grade_record_id
GROUP BY g.isu_name, b.old_isu_fld_name, b.new_isu_fld_name
ORDER BY target_count DESC;


-- ===================== STEP 2 : 백필 =====================

-- STEP 1 이후 값이 바뀐 행은 건드리지 않는다.
UPDATE grade_record g
JOIN grade_record_isu_field_backfill_639 b ON b.grade_record_id = g.grade_record_id
SET g.isu_fld_name = b.new_isu_fld_name
WHERE g.isu_fld_name <=> b.old_isu_fld_name;


-- ===================== STEP 3 : 검증 =====================

-- 0 이어야 한다. STEP 1 이후 사용자가 지우거나 다시 저장한 성적은 행이 없어져 제외된다.
SELECT COUNT(*) AS not_applied
FROM grade_record g
JOIN grade_record_isu_field_backfill_639 b ON b.grade_record_id = g.grade_record_id
WHERE g.isu_fld_name <=> b.old_isu_fld_name;

-- STEP 0 과 같은 쿼리로 남은 건수를 비교한다.
SELECT s.academic_year, g.isu_name, COUNT(*) AS empty_count
FROM grade_record g
JOIN semester s ON s.semester_id = g.semester_id
WHERE g.isu_fld_name IS NULL OR TRIM(g.isu_fld_name) IN ('', 'INU핵심교양')
GROUP BY s.academic_year, g.isu_name
ORDER BY s.academic_year, g.isu_name;


-- ===================== 되돌리기 (필요할 때만) =====================

-- UPDATE grade_record g
-- JOIN grade_record_isu_field_backfill_639 b ON b.grade_record_id = g.grade_record_id
-- SET g.isu_fld_name = b.old_isu_fld_name
-- WHERE g.isu_fld_name <=> b.new_isu_fld_name;
