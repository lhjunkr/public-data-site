-- 12/11 서류 사전 초안용: 서류 칸 원문을 내보낸다(공개 정책 원문만, 개인정보 없음). 읽기만 한다.
-- 결과는 build/guide-docs-raw.tsv (탭 구분, 줄바꿈은 \n 으로 바뀌어 한 줄에 한 정책)
SELECT p.id, p.source, p.required_documents
FROM policy p
WHERE p.active = TRUE AND p.hidden = FALSE
  AND CHAR_LENGTH(TRIM(COALESCE(p.required_documents, ''))) >= 2
ORDER BY p.id;
