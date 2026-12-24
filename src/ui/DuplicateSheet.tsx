import type { Duplicate } from '../core/duplicates.ts';
import { dateTime } from '../core/format.ts';
import { jobThumbs } from '../core/media.ts';
import type { Job } from '../core/types.ts';
import type { Lang } from '../i18n.ts';
import { useT } from '../i18n.ts';
import { Icon } from './Icon.tsx';
import { Sheet, SiteAvatar, Thumb } from './common.tsx';
import { jobIcon } from './jobs.ts';

/** What to do about links that were downloaded before: get them again, only the new ones, or nothing. */
export type DuplicateAnswer = 'all' | 'new' | 'none';

interface Props {
  dups: Duplicate[];
  /** How many of the asked links are new. */
  fresh: number;
  lang: Lang;
  onAnswer: (a: DuplicateAnswer) => void;
  /** Show the copy that is already on the phone. */
  onOpen: (j: Job) => void;
}

const SHOWN = 5;

/** "You already downloaded this on 24 Dec 2026, 5:30 pm. Download it again?" */
export function DuplicateSheet({ dups, fresh, lang, onAnswer, onOpen }: Props) {
  const t = useT();
  const many = dups.length + fresh > 1;
  const active = dups.every((d) => d.active);
  const title = many ? t('dup.many', { n: dups.length, total: dups.length + fresh }) : t(active ? 'dup.activeTitle' : 'dup.title');
  return (
    <Sheet
      onClose={() => onAnswer('none')}
      label={title}
      foot={
        <div style={{ display: 'flex', gap: 10 }}>
          <button type="button" className="btn big tonal" style={{ flex: 1 }} onClick={() => onAnswer('all')}>
            {t(many ? 'dup.all' : 'act.again')}
          </button>
          <button type="button" className="btn big" style={{ flex: 1 }} onClick={() => onAnswer(fresh ? 'new' : 'none')}>
            {fresh ? t('dup.onlyNew', { n: fresh }) : t('dup.no')}
          </button>
        </div>
      }
    >
      <h3>{title}</h3>
      <div className="stack">
        {dups.slice(0, SHOWN).map(({ job, active: now, at }) => (
          <div key={job.id} className="media" style={{ gridTemplateColumns: '96px 1fr', margin: 0 }}>
            <Thumb srcs={jobThumbs(job)} icon={jobIcon(job)} />
            <div style={{ minWidth: 0 }}>
              <div className="title" style={{ fontWeight: 700, fontSize: 14 }}>
                {job.title}
              </div>
              <div className="by" style={{ display: 'flex', gap: 6, alignItems: 'center', marginTop: 6, color: 'var(--muted)', fontSize: 13 }}>
                <SiteAvatar site={job.site} />
                <span style={{ whiteSpace: 'normal' }}>{t(now ? 'dup.activeSince' : 'dup.at', { time: dateTime(at, lang) })}</span>
              </div>
            </div>
          </div>
        ))}
        {dups.length > SHOWN ? <p className="note">{t('dup.more', { n: dups.length - SHOWN })}</p> : null}
      </div>
      {!many && !active ? (
        <button type="button" className="btn block ghost" style={{ marginTop: 10 }} onClick={() => onOpen(dups[0]!.job)}>
          <Icon name="play" size={18} fill /> {t('dup.open')}
        </button>
      ) : null}
      <p className="note" style={{ marginTop: 10 }}>
        {t('dup.ask')}
      </p>
    </Sheet>
  );
}
