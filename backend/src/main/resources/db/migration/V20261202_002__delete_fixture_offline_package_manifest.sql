-- 무등산 사건의 고정 manifest 행과 그 행에 딸린 설치 상태 행을 지운다(#70).
-- 이 행은 설치 보고를 저장할 때 들어갔다. 행에는 사건 전체 구역과 상관없는 고정 해시와 지난 만료 시각이 들어 있다.
-- 이 행을 다시 넣던 서버 코드도 #70에서 지웠다. 다른 manifest와 설치 상태는 남긴다.
DELETE FROM offline_package_installation
WHERE offline_package_manifest_id = '77777777-0000-4000-8000-000000000701';

DELETE FROM offline_package_manifest
WHERE id = '77777777-0000-4000-8000-000000000701';
