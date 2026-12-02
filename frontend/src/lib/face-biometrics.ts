/**
 * On-device facial detection, 68-landmark active liveness estimation (EAR blink / head shift),
 * and 128D FaceNet descriptor extraction backed by locally bundled models (/models/*).
 */

export type FaceCaptureFrame = {
  descriptor: number[];
  eyeAspectRatio: number;
  noseX: number;
  noseY: number;
  score: number;
};

let loadPromise: Promise<void> | null = null;
let faceApiMod: typeof import("@vladmandic/face-api") | null = null;

async function getFaceApi() {
  if (!faceApiMod) {
    faceApiMod = await import("@vladmandic/face-api");
  }
  return faceApiMod;
}

export async function loadFaceModels(): Promise<void> {
  if (!loadPromise) {
    loadPromise = (async () => {
      const api = await getFaceApi();
      const base = "/models";
      await Promise.all([
        api.nets.tinyFaceDetector.loadFromUri(base),
        api.nets.faceLandmark68TinyNet.loadFromUri(base),
        api.nets.faceRecognitionNet.loadFromUri(base),
      ]);
    })();
  }
  try {
    await loadPromise;
  } catch (err) {
    loadPromise = null;
    throw err;
  }
}

type Pt = { x: number; y: number };

function dist(a: Pt, b: Pt): number {
  return Math.hypot(a.x - b.x, a.y - b.y);
}

function eyeAspectRatio(eye: Pt[]): number {
  if (eye.length < 6) return 0.3;
  const v1 = dist(eye[1], eye[5]);
  const v2 = dist(eye[2], eye[4]);
  const h = Math.max(1e-3, dist(eye[0], eye[3]));
  return (v1 + v2) / (2.0 * h);
}

export async function detectSingleFaceFrame(video: HTMLVideoElement): Promise<FaceCaptureFrame | null> {
  const api = await getFaceApi();
  const det = await api
    .detectSingleFace(video, new api.TinyFaceDetectorOptions({ inputSize: 320, scoreThreshold: 0.45 }))
    .withFaceLandmarks(true)
    .withFaceDescriptor();

  if (!det) return null;

  const leftEye = det.landmarks.getLeftEye();
  const rightEye = det.landmarks.getRightEye();
  const nose = det.landmarks.getNose();
  const ear = (eyeAspectRatio(leftEye) + eyeAspectRatio(rightEye)) / 2;
  const noseTip = nose[3] ?? nose[0] ?? { x: det.detection.box.x + det.detection.box.width / 2, y: det.detection.box.y + det.detection.box.height / 2 };

  return {
    descriptor: Array.from(det.descriptor, (v) => Number(v.toFixed(6))),
    eyeAspectRatio: ear,
    noseX: noseTip.x / Math.max(1, det.detection.box.width),
    noseY: noseTip.y / Math.max(1, det.detection.box.height),
    score: det.detection.score,
  };
}

/**
 * Evaluates active liveness across two or more captured frames within a live session:
 * passes when eye aspect ratio changes naturally (blink/squint) or nose pose shifts subtly,
 * helping reject static printed photos held motionless in front of the camera.
 */
export function hasLivenessMotion(frames: FaceCaptureFrame[]): boolean {
  if (frames.length < 2) return false;
  let minEar = Infinity;
  let maxEar = -Infinity;
  let minNx = Infinity;
  let maxNx = -Infinity;
  let minNy = Infinity;
  let maxNy = -Infinity;

  for (const f of frames) {
    if (f.eyeAspectRatio < minEar) minEar = f.eyeAspectRatio;
    if (f.eyeAspectRatio > maxEar) maxEar = f.eyeAspectRatio;
    if (f.noseX < minNx) minNx = f.noseX;
    if (f.noseX > maxNx) maxNx = f.noseX;
    if (f.noseY < minNy) minNy = f.noseY;
    if (f.noseY > maxNy) maxNy = f.noseY;
  }

  const blinkDelta = maxEar - minEar;
  const poseShift = Math.hypot(maxNx - minNx, maxNy - minNy);
  return blinkDelta >= 0.035 || poseShift >= 0.035;
}
