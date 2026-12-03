import { useEffect, useRef, useState } from 'react';
import { BrowserQRCodeReader } from '@zxing/browser';

function readCheckInCode(text) {
  let url;
  try {
    url = new URL(text);
  } catch {
    return null;
  }

  if (url.origin !== window.location.origin || url.pathname !== window.location.pathname) return null;

  const id = url.searchParams.get('check_in');
  const token = new URLSearchParams(url.hash.slice(1)).get('token');
  if (!/^[1-9][0-9]{0,18}$/.test(id ?? '') || !/^[A-Za-z0-9_-]{43}$/.test(token ?? '')) return null;
  return { id, token };
}

export default function CheckInQrScanner({ onScan, onClose }) {
  const dialogRef = useRef(null);
  const videoRef = useRef(null);
  const [ready, setReady] = useState(false);
  const [error, setError] = useState('');

  useEffect(() => {
    const dialog = dialogRef.current;
    const video = videoRef.current;
    if (!dialog.open) dialog.showModal();

    let active = true;
    let stream;
    let controls;

    function stopCamera() {
      controls?.stop();
      controls = null;
      stream?.getTracks().forEach((track) => track.stop());
      stream = null;
    }

    async function startCamera() {
      if (!navigator.mediaDevices?.getUserMedia) {
        setError('카메라를 사용하려면 HTTPS 또는 localhost에서 페이지를 열어 주세요.');
        return;
      }

      try {
        stream = await navigator.mediaDevices.getUserMedia({
          video: { facingMode: { ideal: 'environment' } },
          audio: false,
        });
        if (!active) {
          stopCamera();
          return;
        }

        const reader = new BrowserQRCodeReader();
        const scanner = await reader.decodeFromStream(stream, video, (result, _error, scanControls) => {
          if (!active || !result) return;
          const checkIn = readCheckInCode(result.getText());
          if (!checkIn) {
            setError('이 페이지에서 발급한 체크인 QR을 보여 주세요.');
            return;
          }

          active = false;
          controls = scanControls;
          stopCamera();
          onScan(checkIn);
        });

        if (active) {
          controls = scanner;
          setReady(true);
        } else {
          scanner.stop();
        }
      } catch (cameraError) {
        stopCamera();
        if (!active) return;
        if (cameraError.name === 'NotAllowedError') {
          setError('브라우저에서 카메라 권한을 허용한 뒤 다시 열어 주세요.');
        } else if (cameraError.name === 'NotFoundError') {
          setError('사용할 수 있는 카메라를 찾지 못했습니다.');
        } else {
          setError('카메라를 열지 못했습니다. 연결과 권한을 확인해 주세요.');
        }
      }
    }

    startCamera();
    return () => {
      active = false;
      stopCamera();
    };
  }, [onScan]);

  return (
    <dialog
      ref={dialogRef}
      className="library-card library-booking-panel"
      aria-labelledby="library-qr-scan-title"
      onClose={onClose}
      style={{ width: 'min(480px, calc(100% - 32px))' }}
    >
      <h2 id="library-qr-scan-title">체크인 QR 스캔</h2>
      {error ? (
        <p className="library-field-error" role="alert">{error}</p>
      ) : (
        <p role="status">{ready ? '카메라에 체크인 QR을 보여 주세요.' : '카메라를 여는 중입니다…'}</p>
      )}
      <video
        ref={videoRef}
        autoPlay
        playsInline
        muted
        aria-label="카메라 미리보기"
        style={{ display: 'block', width: '100%', maxHeight: '50vh', borderRadius: 8, marginBottom: 12 }}
      />
      <form method="dialog">
        <button type="submit" className="library-floor-tab">닫기</button>
      </form>
    </dialog>
  );
}
