/** A person of the directory; the lookup answers more fields, unused here. */
export interface Person {
  id: string;
  /** Profiles, e.g. `['Teacher']`; the first one is the main profile. */
  type?: (string | null)[];
}
