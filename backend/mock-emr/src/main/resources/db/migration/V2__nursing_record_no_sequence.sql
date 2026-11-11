-- 간호기록 번호(record_no)를 받은 기록과 따로 센다. '처음 상태로'가 기록을 지워도 시퀀스는 그대로라 번호가 이어진다.
-- 예전에는 MAX(record_no) + 1 이라 초기화 뒤 EMR-REC-0001 부터 다시 붙었고, 이미 그 번호를 가진 NightinGALE 초안과 겹쳐
-- 서버가 저장 여부를 알 수 없게 됐다(DUPLICATE_RECORD_ID, S15P31C101-742). 새 번호는 그때 붙은 번호와 겹치지 않게 1001 부터.
CREATE SEQUENCE nursing_record_no START WITH 1001;
