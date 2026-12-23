/** Whether a URL leads to the platform itself. */
export const isSameOrigin = (url: string): boolean => {
  try {
    const { origin } = window.location;
    return new URL(url, origin).origin === origin;
  } catch {
    return false;
  }
};
