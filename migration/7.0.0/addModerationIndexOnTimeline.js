db.timeline.createIndex(
    { moderationUri: 1 },
    { partialFilterExpression: { moderationUri: { $exists: true } } }
);
db.timelineMobile.createIndex(
    { moderationUri: 1 },
    { partialFilterExpression: { moderationUri: { $exists: true } } }
);