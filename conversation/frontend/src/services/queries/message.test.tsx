import { renderHook, waitFor } from '@testing-library/react';

import { act } from 'react';
import { wrapper } from '~/mocks/setup';
import { MessageBase } from '~/models';
import { queryClient } from '~/providers';
import { messageService } from '../api';
import { folderQueryKeys } from './folder';
import {
  useDeleteMessage,
  useMarkRead,
  useMarkUnread,
  useMoveMessage,
  useRestoreMessage,
  useSendDraft,
  useTrashMessage,
} from './message';

describe('Message Queries', () => {
  test('use useMarkRead hook to mark as read messages', async () => {
    const { result } = renderHook(() => useMarkRead(), {
      wrapper,
    });

    const messageServiceSpy = vi.spyOn(messageService, 'toggleUnread');

    const variables = {
      messages: [{ id: '1234', unread: true }] as MessageBase[],
    };

    act(() => {
      result.current.mutate(variables);
    });

    await waitFor(() => {
      expect(messageServiceSpy).toHaveBeenCalledWith(
        variables.messages.map((m) => m.id),
        false,
      );
    });
  });

  test('use useMarkUnread hook to mark as unread messages', async () => {
    const { result } = renderHook(() => useMarkUnread(), {
      wrapper,
    });

    const messageServiceSpy = vi.spyOn(messageService, 'toggleUnread');

    const variables = {
      messages: [
        { id: '1234', unread: false },
        { id: '15619', unread: false },
      ] as MessageBase[],
    };

    act(() => {
      result.current.mutate(variables);
    });

    await waitFor(() => {
      expect(messageServiceSpy).toHaveBeenCalledWith(
        variables.messages.map((m) => m.id),
        true,
      );
    });
  });

  test('use useTrashMessage hook to move messages to trash', async () => {
    const { result } = renderHook(() => useTrashMessage(), { wrapper });

    const messageServiceSpy = vi.spyOn(messageService, 'moveToFolder');

    const variables = { id: ['1234', '5678'] };

    act(() => {
      result.current.mutate(variables);
    });

    await waitFor(() => {
      expect(messageServiceSpy).toHaveBeenCalledWith('trash', variables.id);
    });
  });

  test('use useMoveMessage hook to remove messages from their folder, refreshing every origin folder', async () => {
    const { result } = renderHook(() => useMoveMessage(), { wrapper });

    vi.spyOn(messageService, 'moveToFolder').mockResolvedValue(undefined);
    const invalidateSpy = vi.spyOn(queryClient, 'invalidateQueries');

    act(() => {
      result.current.mutate({ folderId: 'inbox', id: ['1234', '5678'] });
    });

    await waitFor(() => {
      ['inbox', 'outbox', 'draft'].forEach((originFolderId) =>
        expect(invalidateSpy).toHaveBeenCalledWith({
          queryKey: folderQueryKeys.messages(originFolderId),
        }),
      );
    });
  });

  test('use useRestoreMessage hook to restore messages from trash', async () => {
    const { result } = renderHook(() => useRestoreMessage(), { wrapper });

    const messageServiceSpy = vi.spyOn(messageService, 'restore');

    const variables = { id: ['1234', '5678'] };

    act(() => {
      result.current.mutate(variables);
    });

    await waitFor(() => {
      expect(messageServiceSpy).toHaveBeenCalledWith(variables.id);
    });
  });

  test('use useDeleteMessage hook to delete messages', async () => {
    const { result } = renderHook(() => useDeleteMessage(), { wrapper });

    const messageServiceSpy = vi.spyOn(messageService, 'delete');

    const variables = { id: ['1234', '5678'] };

    act(() => {
      result.current.mutate(variables);
    });

    await waitFor(() => {
      expect(messageServiceSpy).toHaveBeenCalledWith(variables.id);
    });
  });

  describe('useSendDraft', () => {
    const inboxKey = folderQueryKeys.messages('inbox', {});
    const customFolderKey = folderQueryKeys.messages('folder_A', {});
    const isInvalidated = (queryKey: string[]) =>
      queryClient.getQueryState(queryKey)?.isInvalidated;

    beforeEach(() => {
      vi.spyOn(messageService, 'send').mockResolvedValue({
        id: 'draft',
      } as Awaited<ReturnType<typeof messageService.send>>);

      // Always loaded by the menu in the app, decremented when the draft is sent
      queryClient.setQueryData(folderQueryKeys.count('draft'), { count: 1 });
      // The original message is on the second page of the inbox only
      queryClient.setQueryData(inboxKey, {
        pages: [[{ id: 'other' }], [{ id: 'original' }]],
        pageParams: [0, 1],
      });
      queryClient.setQueryData(customFolderKey, {
        pages: [[{ id: 'another' }]],
        pageParams: [0],
      });
    });

    afterEach(() => {
      queryClient.removeQueries({ queryKey: folderQueryKeys.messages() });
      queryClient.removeQueries({ queryKey: folderQueryKeys.count('draft') });
      vi.restoreAllMocks();
    });

    test('invalidates only the lists containing the original message', async () => {
      const { result } = renderHook(() => useSendDraft(), { wrapper });

      act(() => {
        result.current.mutate({ draftId: 'draft', inReplyToId: 'original' });
      });

      await waitFor(() => expect(result.current.isSuccess).toBe(true));
      expect(isInvalidated(inboxKey)).toBe(true);
      expect(isInvalidated(customFolderKey)).toBe(false);
    });

    test('does not invalidate these lists when there is no original message', async () => {
      const { result } = renderHook(() => useSendDraft(), { wrapper });

      act(() => {
        result.current.mutate({ draftId: 'draft' });
      });

      await waitFor(() => expect(result.current.isSuccess).toBe(true));
      expect(isInvalidated(inboxKey)).toBe(false);
      expect(isInvalidated(customFolderKey)).toBe(false);
    });
  });
});
