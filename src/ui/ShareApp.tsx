import { useMemo } from 'react';
import { APP_LINK, inCorner, inMiddle, qrMatrix } from '../core/shareApp.ts';
import { useT } from '../i18n.ts';
import { Icon } from './Icon.tsx';
import { Sheet } from './common.tsx';

const R = 0.42;

/**
 * One module: a full square whose corners are rounded only where nothing touches them, so neighbours join into
 * smooth shapes. Separate round dots look similar but leave gaps that some cameras cannot read.
 */
function modulePath(x: number, y: number, ink: (x: number, y: number) => boolean): string {
  const [up, right, down, left] = [ink(x, y - 1), ink(x + 1, y), ink(x, y + 1), ink(x - 1, y)];
  const r = (a: boolean, b: boolean) => (a || b ? 0 : R);
  const [tl, tr, br, bl] = [r(up, left), r(up, right), r(down, right), r(down, left)];
  const arc = (c: number, dx: number, dy: number) => (c ? `a${c} ${c} 0 0 1 ${dx * c} ${dy * c}` : '');
  return `M${x + tl} ${y}H${x + 1 - tr}${arc(tr, 1, 1)}V${y + 1 - br}${arc(br, -1, 1)}H${x + bl}${arc(bl, -1, -1)}V${y + tl}${arc(tl, 1, -1)}z`;
}

/** OnePlace's QR code: smooth shapes in the app's colours, with the app icon and "buildcool" in the middle. */
export function AppQr({ link = APP_LINK }: { link?: string }) {
  const m = useMemo(() => qrMatrix(link), [link]);
  const n = m.length;
  const c = n / 2;
  const ink = (x: number, y: number) => !!m[y]?.[x] && !inCorner(x, y, n) && !inMiddle(x, y, n);
  const dots = m.flatMap((row, y) => row.map((_, x) => (ink(x, y) ? modulePath(x, y, ink) : ''))).join('');
  // Always dark on white, also in the dark theme: that is what cameras read best. 4 modules of margin all round.
  return (
    <svg className="app-qr" viewBox={`-4 -4 ${n + 8} ${n + 8}`} role="img" aria-label="QR code: OnePlace by buildcool">
      <defs>
        <linearGradient id="qr-ink" gradientUnits="userSpaceOnUse" x1="0" y1="0" x2={n} y2={n}>
          <stop offset="0" stopColor="#3e31c9" />
          <stop offset="1" stopColor="#7e22ce" />
        </linearGradient>
        <linearGradient id="qr-icon" x1="0" y1="0" x2="1" y2="1">
          <stop offset="0" stopColor="#5b4cf0" />
          <stop offset="1" stopColor="#a855f7" />
        </linearGradient>
      </defs>
      <rect x="-4" y="-4" width={n + 8} height={n + 8} fill="#fff" />
      <path d={dots} fill="url(#qr-ink)" />
      {[
        [0, 0],
        [n - 7, 0],
        [0, n - 7],
      ].map(([x, y]) => (
        <g key={`${x},${y}`}>
          <rect x={x! + 0.5} y={y! + 0.5} width="6" height="6" rx="1.5" fill="none" stroke="url(#qr-ink)" strokeWidth="1" />
          <rect x={x! + 2} y={y! + 2} width="3" height="3" rx=".8" fill="url(#qr-ink)" />
        </g>
      ))}
      <rect x={c - 3.5} y={c - 4.9} width="7" height="7" rx="2.1" fill="url(#qr-icon)" />
      <path d={`M${c} ${c - 3.4}v2.7m-1.35 -1.35l1.35 1.35l1.35 -1.35M${c - 1.8} ${c + 0.7}h3.6`} fill="none" stroke="#fff" strokeWidth=".75" strokeLinecap="round" strokeLinejoin="round" />
      <text x={c} y={c + 4.6} textAnchor="middle" fontSize="2.3" fontWeight="800" fill="#2b2191" textLength="11" lengthAdjust="spacingAndGlyphs">
        buildcool
      </text>
    </svg>
  );
}

/** Give OnePlace to a friend: they scan the code, or get the link in any chat app. */
export function ShareAppSheet({ onClose, onShare, onCopy }: { onClose: () => void; onShare: () => void; onCopy: () => void }) {
  const t = useT();
  return (
    <Sheet
      onClose={onClose}
      label={t('app.share')}
      foot={
        <div style={{ display: 'flex', gap: 10 }}>
          <button type="button" className="btn big tonal" style={{ flex: 1 }} onClick={onCopy}>
            <Icon name="copy" /> {t('act.copyLink')}
          </button>
          <button type="button" className="btn big" style={{ flex: 1 }} onClick={onShare}>
            <Icon name="share" /> {t('act.share')}
          </button>
        </div>
      }
    >
      <h3 style={{ textAlign: 'center' }}>{t('app.share')}</h3>
      <AppQr />
      <p className="note" style={{ textAlign: 'center' }}>
        {t('app.scan')}
      </p>
    </Sheet>
  );
}
