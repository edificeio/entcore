import {
  type Case,
  type CaseAttachment,
  type Decision,
  type JsonObject,
  type Reason,
  type Status,
} from '~/models';

/** Structure of the mocked connected user (see `mocks/handlers.ts`). */
export const MOCK_STRUCTURE_ID = 'd4c3b2a1';

/** Another structure, whose cases must never be listed in `MOCK_STRUCTURE_ID`. */
export const OTHER_MOCK_STRUCTURE_ID = 'f9e8d7c6';

/**
 * Case numbers of `OTHER_MOCK_STRUCTURE_ID`, kept apart from those of `MOCK_STRUCTURE_ID`
 * (1 to `count`), so the structure of a case can be read from its id.
 */
const OTHER_STRUCTURE_FIRST_CASE = 101;
const OTHER_STRUCTURE_CASES_COUNT = 5;

/** Authors of the reported contents. */
const AUTHORS = [
  { id: 'u-001', firstName: 'Jean', lastName: 'QUILLE' },
  { id: 'u-002', firstName: 'Marie', lastName: 'CURIE' },
  { id: 'u-003', firstName: 'Paul', lastName: 'MARTIN' },
];

/** People who report contents. */
const REPORTERS = [
  { id: 'r-001', displayName: 'NOKA Louis' },
  { id: 'r-002', displayName: 'BERNARD Chloé' },
  { id: 'r-003', displayName: 'PETIT Hugo' },
  { id: 'r-004', displayName: 'ROUX Léa' },
];

/** Profiles of these people in the directory; null once their account is deleted. */
export const MOCK_PROFILES: Record<string, string | null> = {
  'u-001': 'Student',
  'u-002': 'Teacher',
  'u-003': null,
  'r-001': 'Student',
  'r-002': 'Teacher',
  'r-003': 'Relative',
  'r-004': null,
};

const SOURCES = [
  { module: 'news', type: 'message', title: 'Sortie scolaire annulée' },
  { module: 'blog', type: 'post', title: 'Retour sur la kermesse' },
  { module: 'conversation', type: 'message', title: 'Re: devoirs de maths' },
  { module: 'wiki', type: 'page', title: 'Règlement intérieur' },
];

const REASONS: Reason[] = [
  'HATRED',
  'HARASSMENT',
  'VIOLENT_SCORNFUL',
  'NUDITY',
  'FAKE_NEWS',
  'OTHER',
];

const STATUSES: Status[] = [
  'PENDING',
  'PENDING',
  'PENDING',
  'QUARANTINE',
  'RESOURCE_DELETED',
  'RESOURCE_KEPT',
];

const uuid = (prefix: string, n: number) =>
  `${prefix}-0000-4000-8000-${String(n).padStart(12, '0')}`;

const isoDate = (daysAgo: number) =>
  new Date(
    Date.UTC(2026, 10, 5, 10, 12, 36) - daysAgo * 86_400_000,
  ).toISOString();

/**
 * Several decisions for the history tab, listed out of order so the sort shows.
 * The case status is the most recent one, as the case card displays it.
 */
const historyDecisions = (n: number, status: Status): Decision[] => {
  const at = (hoursLater: number) =>
    new Date(Date.parse(isoDate(n)) + hoursLater * 3_600_000).toISOString();
  return [
    {
      id: uuid('dec2', n),
      userId: 'a1b2c3d4',
      displayName: 'Super adml',
      status,
      comment: 'Contenu conservé\naprès vérification\navec la direction.',
      createdAt: at(5),
    },
    {
      id: uuid('dec0', n),
      userId: 'a1b2c3d4',
      displayName: 'Super adml',
      status: 'PENDING',
      comment: '',
      createdAt: at(1),
    },
    {
      id: uuid('dec1', n),
      userId: 'e5f6a7b8',
      displayName: 'BENOIT Kiliane',
      status: 'QUARANTINE',
      comment: 'Masqué le temps de vérifier les propos signalés.',
      createdAt: at(3),
    },
  ];
};

/** Files of a message copy: one inserted in the body, the others attached. */
const conversationAttachments = (n: number): CaseAttachment[] =>
  [
    { filename: 'consigne.pdf', embedded: true },
    { filename: 'Capture d’écran 2026-12-16 à 17.24.14.jpeg', embedded: false },
    {
      filename:
        'Autorisation de sortie scolaire au musée des sciences, version signée par les deux parents.pdf',
      embedded: false,
    },
    { filename: 'sortie.pdf', embedded: false },
  ].map(({ filename, embedded }, i) => ({
    // A real UUID: the admin only links stored files
    id: `5973b00${i}-0000-4000-8000-${String(n).padStart(12, '0')}`,
    filename,
    contentType: filename.endsWith('.pdf') ? 'application/pdf' : 'image/jpeg',
    embedded,
  }));

const text = (value: string, ...marks: JsonObject[]): JsonObject => ({
  type: 'text',
  text: value,
  ...(marks.length > 0 && { marks }),
});

const paragraph = (...content: JsonObject[]): JsonObject => ({
  type: 'paragraph',
  content,
});

const textStyle = (attrs: JsonObject): JsonObject => ({
  type: 'textStyle',
  attrs,
});

const listItem = (value: string): JsonObject => ({
  type: 'listItem',
  content: [paragraph(text(value))],
});

/** Row of a table wider than a phone, to check that it scrolls in the copy. */
const tableRow = (
  type: 'tableHeader' | 'tableCell',
  ...cells: string[]
): JsonObject => ({
  type: 'tableRow',
  content: cells.map((cell) => ({
    type,
    attrs: { colspan: 1, rowspan: 1, colwidth: [250] },
    content: [paragraph(text(cell))],
  })),
});

/** What a message can hold, in the shape observed on the recette. */
const FORMATTED_CONTENT: JsonObject[] = [
  { type: 'heading', attrs: { level: 1 }, content: [text('Titre 1')] },
  { type: 'heading', attrs: { level: 2 }, content: [text('Titre 2')] },
  paragraph(
    text('Texte grand', textStyle({ fontSize: '18px' })),
    text(' et '),
    text('cursif', textStyle({ fontFamily: 'Ecriture A' })),
    text(' et '),
    text('orange', textStyle({ color: 'rgb(255, 141, 46)' })),
    text(' et '),
    text('surligné', {
      type: 'customHighlight',
      attrs: { color: 'rgb(250, 234, 156)' },
    }),
    text(' et '),
    text('gras', { type: 'bold' }),
  ),
  ...['info', 'warning'].map((type) => ({
    type: 'information-pane',
    attrs: { type },
    content: [paragraph(text(`Volet ${type}`))],
  })),
  {
    type: 'bulletList',
    content: [listItem('Première puce'), listItem('Seconde puce')],
  },
  {
    type: 'orderedList',
    attrs: { start: 1 },
    content: [listItem('Un'), listItem('Deux')],
  },
  {
    type: 'table',
    content: [
      tableRow('tableHeader', 'Lundi', 'Mardi', 'Mercredi', 'Jeudi'),
      tableRow('tableCell', 'Maths', 'Français', 'Sport', 'Anglais'),
    ],
  },
  paragraph({
    type: 'inlineMath',
    attrs: { latex: '\\frac{-b + \\sqrt{b^2 - 4ac}}{2a}' },
  }),
  // Neither link has a target, as when the author sets none
  paragraph(
    text('Lien externe', {
      type: 'hyperlink',
      attrs: { href: 'https://www.example.org', target: null },
    }),
    text(' et '),
    {
      type: 'linker',
      attrs: {
        'href': '/actualites/threads/207',
        'target': null,
        'title': 'Actualité de la classe',
        'data-id': '207',
        'data-app-prefix': 'actualites',
      },
    },
    text(' dans le texte'),
  ),
];

/**
 * Copy of a reply, as the conversation module sends it: the sender name is
 * missing, as observed on the recette, and the quoted history follows the text.
 */
const conversationBody = (
  authorId: string,
  sendingDate: string,
  caseId: string,
  attachments: CaseAttachment[],
): JsonObject => ({
  body: {
    type: 'doc',
    content: [
      paragraph(text('Contenu signalé')),
      ...FORMATTED_CONTENT,
      {
        type: 'attachments',
        attrs: {
          links: attachments
            .filter(({ embedded }) => embedded)
            .map(({ id, filename, contentType }) => ({
              href: `/moderation/api/v1/attachments/${caseId}/${id}`,
              name: filename,
              dataContentType: contentType,
            })),
        },
      },
      {
        // Node name of @edifice.io/tiptap-extensions, typo included
        type: 'converstationHistory',
        content: [paragraph(text('Message cité dans la réponse'))],
      },
    ],
  },
  metadata: {
    from: { id: authorId, displayName: null },
    sendingDate,
    to: {
      users: [{ id: 'r-001', displayName: 'NOKA Louis' }],
      groups: [{ id: 'g-001', name: 'Classe 6eA' }],
    },
    cc: { users: [], groups: [] },
    cci: { users: [], groups: [] },
  },
});

/** Build a deterministic fake case, so the mock data is stable between reloads. */
const buildCase = (n: number): Case => {
  const author = AUTHORS[n % AUTHORS.length];
  const source = SOURCES[n % SOURCES.length];
  const status = STATUSES[n % STATUSES.length];
  const reportsCount = (n % 3) + 1;
  const isMessage = source.module === 'conversation';
  const attachments = isMessage ? conversationAttachments(n) : [];

  return {
    id: uuid('case', n),
    module: source.module,
    type: source.type,
    path: `/${source.module}/${uuid('res', n)}`,
    createdAt: isoDate(n),
    modifiedAt: isoDate(n),
    status,
    title: `${source.title} #${n}`,
    authorId: author.id,
    authorDisplayName: `${author.lastName} ${author.firstName}`,
    authorFirstName: author.firstName,
    authorLastName: author.lastName,
    references: `${source.module.toUpperCase()}-${String(n).padStart(3, '0')}`,
    body: isMessage
      ? conversationBody(
          author.id,
          isoDate(n + 1),
          uuid('case', n),
          attachments,
        )
      : { type: 'doc', content: [{ type: 'text', text: 'Contenu signalé' }] },
    attachments,
    reports: Array.from({ length: reportsCount }, (_, i) => {
      const reporter = REPORTERS[(n + i) % REPORTERS.length];
      return {
        id: uuid(`rep${i}`, n),
        reporterId: reporter.id,
        displayName: reporter.displayName,
        reason: REASONS[(n + i) % REASONS.length],
        comment: `Commentaire du signalement ${i + 1}`,
        createdAt: isoDate(n),
      };
    }),
    decisions:
      status === 'PENDING'
        ? []
        : n === 3
          ? historyDecisions(n, status)
          : [
              {
                id: uuid('dec', n),
                userId: 'a1b2c3d4',
                displayName: 'Super adml',
                status,
                comment: 'Décision de test',
                createdAt: isoDate(n),
              },
            ],
  };
};

/**
 * Fresh copy of the mocked cases (handlers mutate it when a decision is posted):
 * `count` cases in `MOCK_STRUCTURE_ID`, then a few in `OTHER_MOCK_STRUCTURE_ID`.
 */
export const createMockCases = (count = 45): Case[] => [
  ...Array.from({ length: count }, (_, i) => buildCase(i + 1)),
  ...Array.from({ length: OTHER_STRUCTURE_CASES_COUNT }, (_, i) =>
    buildCase(OTHER_STRUCTURE_FIRST_CASE + i),
  ),
];

/** Structure a mocked case belongs to: the `Case` model has no structure field. */
export const mockStructureIdOf = (caseId: string) =>
  Number(caseId.split('-').pop()) >= OTHER_STRUCTURE_FIRST_CASE
    ? OTHER_MOCK_STRUCTURE_ID
    : MOCK_STRUCTURE_ID;
