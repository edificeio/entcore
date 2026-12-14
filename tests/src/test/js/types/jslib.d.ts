/* Types of the k6 jslib modules imported by URL: TypeScript cannot resolve them. */

declare module "https://jslib.k6.io/k6chaijs/4.3.4.0/index.js" {
  export function describe(name: string, fn: () => void): boolean;
}

declare module "https://jslib.k6.io/formdata/0.0.2/index.js" {
  export class FormData {
    boundary: string;
    append(name: string, value: unknown): void;
    body(): ArrayBuffer;
  }
}
