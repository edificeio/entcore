import { beforeEach, describe, expect, it } from 'vitest';

import {
  MOCK_STRUCTURE_ID,
  OTHER_MOCK_STRUCTURE_ID,
} from '~/mocks/moderation/data';
import { resetModerationMocks } from '~/mocks/moderation/handlers';
import { moderationService } from '.';

describe('moderationService (mocked API)', () => {
  beforeEach(() => resetModerationMocks());

  it('searches cases to process, paginated', async () => {
    const result = await moderationService.searchCases({
      workflowState: 'PENDING',
      structureId: MOCK_STRUCTURE_ID,
    });

    expect(result.page).toBe(0);
    expect(result.items?.length).toBeLessThanOrEqual(result.size);
    expect(result.totalCount).toBeGreaterThan(0);
    result.items?.forEach((c) =>
      expect(['PENDING', 'QUARANTINE']).toContain(c.status),
    );
  });

  it('only searches the cases of the given structure', async () => {
    const search = (structureId: string) =>
      moderationService.searchCases({ workflowState: 'PENDING', structureId });

    const [own, other, unknown] = await Promise.all([
      search(MOCK_STRUCTURE_ID),
      search(OTHER_MOCK_STRUCTURE_ID),
      search('unknown-structure'),
    ]);

    expect(other.totalCount).toBeGreaterThan(0);
    const otherIds = other.items!.map((c) => c.id);
    own.items!.forEach((c) => expect(otherIds).not.toContain(c.id));
    expect(unknown.totalCount).toBe(0);
  });

  it('builds the URL of an attachment, with encoded ids', () => {
    expect(moderationService.attachmentUrl('case/1', '../file')).toBe(
      '/moderation/api/v1/attachments/case%2F1/..%2Ffile',
    );
  });

  it('gets a case by id', async () => {
    const { items } = await moderationService.searchCases({
      workflowState: 'PENDING',
      structureId: MOCK_STRUCTURE_ID,
    });
    const id = items![0].id;

    const found = await moderationService.getCase(id);

    expect(found.id).toBe(id);
    expect(found.reports.length).toBeGreaterThan(0);
  });

  it('moves a case to processed once a closing decision is posted', async () => {
    const { items } = await moderationService.searchCases({
      workflowState: 'PENDING',
      structureId: MOCK_STRUCTURE_ID,
    });
    const id = items![0].id;

    const { id: decisionId } = await moderationService.addDecision(id, {
      status: 'RESOURCE_KEPT',
      comment: 'pas un problème',
    });

    const updated = await moderationService.getCase(id);
    expect(updated.status).toBe('RESOURCE_KEPT');
    expect(updated.decisions?.at(-1)?.id).toBe(decisionId);
  });
});
