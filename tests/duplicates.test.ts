import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';
import { handledSinceCopied, linkKey, splitDuplicates } from '../src/core/duplicates.ts';
import { detect } from '../src/core/links.ts';
import { DEFAULTS, editRequest, quickRequest } from '../src/core/settings.ts';
import type { Job, JobRequest } from '../src/core/types.ts';

const { groups } = JSON.parse(readFileSync(new URL('./link-keys.json', import.meta.url), 'utf8')) as { groups: string[][] };

const A = 'https://www.instagram.com/reel/DAbCdEfGhIj/?igsh=one';
const A2 = 'https://www.instagram.com/reel/DAbCdEfGhIj/?igsh=two';
const B = 'https://www.instagram.com/reel/DZZZZZZZZZZ/?igsh=one';

const req = (url: string, mode: 'video' | 'audio' = 'video'): JobRequest => quickRequest(detect(url), DEFAULTS, mode);
const job = (url: string, extra: Partial<Job> = {}): Job => ({
  id: url,
  url,
  site: 'instagram',
  title: 'T',
  mode: 'video',
  dest: 'video',
  status: 'done',
  progress: 100,
  eta: 0,
  files: [{ uri: 'content://1', name: 'a.mp4', mime: 'video/mp4', size: 1 }],
  createdAt: 1000,
  finishedAt: 2000,
  attempts: 0,
  ...extra,
});

describe('linkKey', () => {
  it('is the same for every link of one video, and different between videos', () => {
    const keys = groups.map((g) => [...new Set(g.map(linkKey))]);
    keys.forEach((k, i) => expect(k, groups[i]!.join(' ')).toHaveLength(1));
    expect(new Set(keys.flat()).size).toBe(groups.length);
  });
  it('does not fail on text that is not a link', () => expect(linkKey('hello')).toBe('hello'));
});

describe('splitDuplicates', () => {
  const dups = (r: JobRequest[], jobs: Job[]) => splitDuplicates(r, jobs).dups;

  it('finds a finished download of the same reel, with its time', () => {
    const { fresh, dups: d } = splitDuplicates([req(A2), req(B)], [job(A)]);
    expect(d).toHaveLength(1);
    expect(d[0]).toMatchObject({ active: false, at: 2000 });
    expect(fresh.map((r) => r.url)).toEqual([detect(B).url]);
  });
  it('says when it is still downloading, before an older finished one', () => {
    const d = dups([req(A)], [job(A), job(A2, { status: 'running', files: [], createdAt: 5000, finishedAt: undefined })]);
    expect(d[0]).toMatchObject({ active: true, at: 5000 });
  });
  it('uses the newest finished one', () => {
    expect(dups([req(A)], [job(A, { finishedAt: 2000 }), job(A, { id: 'n', createdAt: 8000, finishedAt: 9000 })])[0]!.at).toBe(9000);
  });
  it('allows downloads that failed, were canceled or whose files were deleted', () => {
    expect(dups([req(A)], [job(A, { status: 'failed', files: [] }), job(A, { status: 'canceled' }), job(A, { files: [] })])).toEqual([]);
  });
  it('allows the sound of a downloaded video, and a video whose karaoke copy exists', () => {
    expect(dups([req(A, 'audio')], [job(A)])).toEqual([]);
    const edit = { kind: 'karaoke', source: { id: 'x', index: 0 }, keep: 'music', as: 'video' } as const;
    expect(dups([req(A)], [job(A, { edit })])).toEqual([]);
    expect(dups([editRequest({ job: job(A), index: 0, title: 'T', isVideo: true, keep: 'music', as: 'video' })], [job(A)])).toEqual([]);
  });
  it('tells one video from the whole playlist it is in', () => {
    const y = 'https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=PL1';
    expect(dups([req(y)], [job(y, { playlist: true })])).toEqual([]);
    expect(dups([{ ...req(y), args: ['--yes-playlist'] }], [job(y, { playlist: true })])).toHaveLength(1);
  });
  it('knows a short link by the video it led to', () => {
    expect(dups([req('https://www.facebook.com/reel/42')], [job('https://fb.watch/abc/', { link: 'https://m.facebook.com/reel/42/' })])).toHaveLength(1);
  });
  it('keeps a link once when it is pasted twice', () => {
    expect(splitDuplicates([req(A), req(A2)], []).fresh).toHaveLength(1);
  });
});

describe('handledSinceCopied', () => {
  it('is true once the copied link was downloaded another way', () => {
    expect(handledSinceCopied(A2, 900, [job(A)])).toBe(true);
    expect(handledSinceCopied(A2, 900, [job(A, { status: 'failed', files: [] })])).toBe(true);
  });
  it('is false for another link, and when it was copied again later', () => {
    expect(handledSinceCopied(B, 900, [job(A)])).toBe(false);
    expect(handledSinceCopied(A, 1500, [job(A)])).toBe(false);
  });
});
