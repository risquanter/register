# Examples

These scripts drive Risquanter's HTTP API against a running stack. Each one
creates its own workspace, prints what it sends and what comes back, and ends
with the workspace's address in the app. They need `curl` and `jq`, or `http`
(httpie) for the httpie variants. Each takes the server's address as its one
argument, `http://localhost:18080` by default.

## Demos

Each demo comes as a curl script and an httpie script. The two send the same
tree and the same queries, and `tests/bats/check-example-variants.sh` fails when
they drift apart.

| Script | Stack | What it does |
|---|---|---|
| `demo-simple-curl.sh`, `demo-simple-httpie.sh` | in-memory or persistent | Builds a tree of 4 risks under two portfolios and runs queries on it. The [README](../README.md#try-it) starts with it. |
| `demo-enterprise-curl.sh`, `demo-enterprise-httpie.sh` | in-memory or persistent | Builds a financial services tree of 21 risks and runs 24 queries, many in pairs where one change flips the answer. The [VQL reference](../docs/user/VQL-REFERENCE.md) explains them. |
| `demo-mitigations-curl.sh`, `demo-mitigations-httpie.sh` | persistent | Builds a tree, changes it twice, forks a scenario, adds four mitigations there, and reads the figures with and without them. The [Guided tour](../docs/user/GUIDED-TOUR.md) runs the same steps one at a time. |

```bash
./examples/demo-simple-curl.sh
./examples/demo-enterprise-httpie.sh http://localhost:8090
```

The persistent stack is started as [Persistent setup](../docs/operate/PERSISTENT-SETUP.md)
describes.

## Staging scripts

These scripts prepare a workspace for checking a feature of the app by hand.
Each prints the workspace's address and what to click.

| Script | Stack | What it prepares |
|---|---|---|
| `stage-compare-slots.sh` | persistent | Two trees and two scenarios, for comparing cards across trees and scenarios. |
| `stage-history-slider-curl.sh`, `stage-history-slider-httpie.sh` | persistent | A tree with a long history, including a revert, and a scenario with edits of its own, for the history slider. |
| `stage-screenshots.sh` | in-memory or persistent | The enterprise tree, with the address and click path of each screenshot of the app. It reads `demo-enterprise-tree.json`. |

`demo-enterprise-tree.json` is the enterprise tree as one request body.
