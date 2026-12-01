/* eslint-disable no-irregular-whitespace -- zero-width spaces from the original Google Docs export, part of the real content */
/**
 * Fixed welcome message for the "neoconnect" theme — no back-office content
 * exists for this domain yet, so the WAYF v2 editorial panel shows this
 * hardcoded copy instead of calling `/auth/configure/welcome`, both in dev
 * and in production (see useWelcomeMessage).
 */

/**
 * "Découvrir Édifice" Canva video (shared as canva.link/r1pw953fqo7zjgj),
 * embedded in the message: the sanitize options of useWelcomeMessage keep
 * iframes.
 */
const WELCOME_VIDEO_EMBED_URL =
  'https://www.canva.com/design/DAHZ-nC0UGM/b57-gdXOjCEJdeJ6nca9Zg/watch?embed';

export const NEOCONNECT_WELCOME_HTML = `<span id="docs-internal-guid-2e092110-7fff-003e-ef71-8b8af514d6ff" class="ng-scope"><p dir="ltr" style="line-height:1.38;background-color:#ffffff;margin-top:0pt;margin-bottom:0pt;padding:0pt 0pt 4pt 0pt;"><span style="font-size: 18pt; font-family: Arial, sans-serif; color: #3030d1; background-color: transparent; font-weight: 700; font-variant-numeric: normal; font-variant-east-asian: normal; font-variant-alternates: normal; font-variant-position: normal; font-variant-emoji: normal; vertical-align: baseline; white-space-collapse: preserve;">Bienvenue sur Édifice&nbsp;</span></p><br><p dir="ltr" style="line-height:1.38;margin-top:0pt;margin-bottom:0pt;"><span style="font-size: 11pt; font-family: Arial, sans-serif; background-color: transparent; font-variant-numeric: normal; font-variant-east-asian: normal; font-variant-alternates: normal; font-variant-position: normal; font-variant-emoji: normal; vertical-align: baseline; white-space-collapse: preserve;">Bienvenue sur Édifice, le réseau collaboratif conçu pour les collèges et lycées. Découvrez votre espace en quelques minutes en visionnant la vidéo ci-dessous.</span></p><br><p dir="ltr" style="line-height:1.38;margin-top:0pt;margin-bottom:0pt;"></p><p style="line-height:1.38;margin-top:0pt;margin-bottom:0pt;"></p><div style="text-align:center;"><div style="width:100%;max-width:560px;margin-inline:auto;aspect-ratio:16/9;border-radius:8px;overflow:hidden;"><iframe src="${WELCOME_VIDEO_EMBED_URL}" title="Découvrir Édifice" width="100%" height="100%" style="display:block;width:100%;height:100%;border:none;" allowfullscreen="allowfullscreen"></iframe></div>​</div>​<span style="background-color: transparent;">​</span><p></p></span>`;
