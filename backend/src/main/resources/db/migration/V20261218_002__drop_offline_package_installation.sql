-- 오프라인 패키지 설치 상태 보고를 없앴으므로 서버에 보고를 저장하던 테이블을 지운다(#82).
-- 사건에 들어갈 수 있는지는 업무폰에 저장한 다 받은 버전으로 확인된다. manifest와 파기 표식은 남긴다.
DROP TABLE offline_package_installation;
