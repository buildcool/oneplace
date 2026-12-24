import { createElement as h } from 'react';
import { renderToString } from 'react-dom/server';
import { describe, expect, it } from 'vitest';
import { APP_LINK, QR_CLEAR, qrMatrix } from '../src/core/shareApp.ts';
import { AppQr, ShareAppSheet } from '../src/ui/ShareApp.tsx';

describe('share OnePlace', () => {
  it('points to the newest official release', () => expect(APP_LINK).toBe('https://github.com/buildcool/oneplace/releases/latest'));

  it('leaves out few enough modules for the code to still scan', () => {
    const n = qrMatrix(APP_LINK).length;
    // Level H repairs about 30%; stay far below it, because dirt and glare cost some too.
    expect((QR_CLEAR.w * QR_CLEAR.h) / (n * n)).toBeLessThan(0.1);
  });

  it('draws the code with the name in the middle, and both buttons', () => {
    expect(renderToString(h(AppQr))).toContain('buildcool');
    const html = renderToString(h(ShareAppSheet, { onClose: () => {}, onShare: () => {}, onCopy: () => {} }));
    expect(html).toContain('Share OnePlace');
    expect(html).toContain('Copy link');
  });
});
