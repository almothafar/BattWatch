# graphify labels are refreshed by hand

`graphify update` rebuilds the code graph for free and runs every Monday on master (`graphify-refresh.yml`), while `graphify label` asks an AI model to name the graph's clusters, costs money on every run, and stays manual (#318). The graph is a navigation aid nothing builds on: an unnamed cluster answers `graphify query` the same as a named one, and only `GRAPH_REPORT.md`'s headings get harder to skim.

## Considered Options

- **A schedule, a "Run workflow" button, or an API-key secret for labelling**: turned down in #318. A recurring bill and a stored secret would buy only easier headings.
- **Notify only**, a free weekly job that warns when the names go stale (`graphify check-update`): turned down in #318 too. Stale names are only cosmetic, so a weekly warning about them would be noise.
