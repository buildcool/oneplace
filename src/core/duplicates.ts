import { baseHost, cleanUrl, detect } from './links.ts';
import type { Job, JobRequest } from './types.ts';

// "You already downloaded this": the same video under any of its links. The 1-tap shares, the tile and the
// floating button do the same natively (queue/LinkKey.kt); tests/link-keys.json keeps the two in step.

/** The same video, reel or post has the same key, whichever way its link is written. */
export function linkKey(raw: string): string {
  const l = detect(raw);
  if (l.id) return `${l.site === 'ytmusic' ? 'youtube' : l.site}:${l.id}`;
  const url = cleanUrl(raw.trim());
  try {
    const u = new URL(url);
    const query = [...u.searchParams].map(([k, v]) => `${k}=${v}`).sort().join('&');
    return `${baseHost(u.hostname)}${u.pathname.replace(/\/+$/, '')}${query ? `?${query}` : ''}`;
  } catch {
    return url;
  }
}

type Wanted = Pick<JobRequest, 'url' | 'mode' | 'args' | 'edit'>;

/** Its video, its sound and its thumbnail are different downloads (a post's photos count with its video). */
const what = (mode: Job['mode'], playlist: boolean) => `${mode === 'audio' || mode === 'thumbnail' ? mode : 'media'}${playlist ? '+list' : ''}`;

const keyOf = (r: Wanted) => `${what(r.mode, r.args.includes('--yes-playlist'))} ${linkKey(r.url)}`;

export interface Duplicate {
  req: JobRequest;
  job: Job;
  /** Still downloading or waiting; otherwise its files are on the phone. */
  active: boolean;
  /** When it was downloaded (or added, while it is still downloading). */
  at: number;
}

const isActive = (j: Job) => j.status === 'running' || j.status === 'queued' || j.status === 'paused';

/** Which of these are on the phone or downloading already. Links repeated within [reqs] are kept once. */
export function splitDuplicates(reqs: JobRequest[], jobs: Job[]): { fresh: JobRequest[]; dups: Duplicate[] } {
  const had = new Map<string, Job>();
  for (const j of jobs) {
    if (j.edit || !(isActive(j) || (j.status === 'done' && j.files.length))) continue;
    const key = `${what(j.mode, !!j.playlist)} ${linkKey(j.link ?? j.url)}`;
    const other = had.get(key);
    // One that is downloading now says more than an old one; then the newest.
    if (!other || Number(isActive(j)) > Number(isActive(other)) || (isActive(j) === isActive(other) && j.createdAt > other.createdAt)) had.set(key, j);
  }
  const seen = new Set<string>();
  const fresh: JobRequest[] = [];
  const dups: Duplicate[] = [];
  for (const req of reqs) {
    if (req.edit) {
      fresh.push(req);
      continue;
    }
    const key = keyOf(req);
    if (seen.has(key)) continue;
    seen.add(key);
    const job = had.get(key);
    if (job) dups.push({ req, job, active: isActive(job), at: job.finishedAt ?? job.createdAt });
    else fresh.push(req);
  }
  return { fresh, dups };
}

/**
 * Was this copied link already dealt with after it was copied (from the tile, the floating button, a share or
 * the sheet)? Then opening OnePlace must not start it a second time. [at]: when it was copied, 0 = unknown.
 */
export function handledSinceCopied(url: string, at: number, jobs: Job[]): boolean {
  const key = linkKey(url);
  return jobs.some((j) => !j.edit && j.createdAt >= at && linkKey(j.link ?? j.url) === key);
}
