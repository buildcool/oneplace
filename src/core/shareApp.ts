import qrcode from 'qrcode-generator';
import { RELEASES_PAGE } from './update.ts';

/** Where a friend gets OnePlace: always the newest official release. */
export const APP_LINK = `${RELEASES_PAGE}/latest`;

/** The clear middle of the QR code, in modules: the app icon and the maker's name go there. */
export const QR_CLEAR = { w: 13, h: 11 };

/**
 * The QR code's dark modules. Highest error correction (30% may be missing), so it still scans with the
 * middle taken out for the icon.
 */
export function qrMatrix(text: string): boolean[][] {
  const qr = qrcode(0, 'H');
  qr.addData(text);
  qr.make();
  const n = qr.getModuleCount();
  return Array.from({ length: n }, (_, y) => Array.from({ length: n }, (_, x) => qr.isDark(y, x)));
}

/** Drawn as part of the three big corner squares, not as a dot. */
export const inCorner = (x: number, y: number, n: number) => (x < 7 && y < 7) || (x >= n - 7 && y < 7) || (x < 7 && y >= n - 7);

/** Left empty for the icon and name. */
export const inMiddle = (x: number, y: number, n: number) => Math.abs(x - (n - 1) / 2) <= (QR_CLEAR.w - 1) / 2 && Math.abs(y - (n - 1) / 2) <= (QR_CLEAR.h - 1) / 2;
