# Deploying the backend to AWS

The backend runs on Elastic Beanstalk (Docker platform, one 2 GB instance).
Always deploy with the script, which builds the jar on your machine and ships
only the jar:

```bash
scripts/deploy-eb.sh            # deploy origin/main
scripts/deploy-eb.sh <git-ref>  # deploy another commit
DRY_RUN=1 scripts/deploy-eb.sh  # build the bundle into target/ only
```

It needs the AWS CLI (signed in to the account), Maven and Java 17. It builds
in a throw-away checkout, so a backend running locally from `target/` is not
affected. It waits until the environment is Ready and `/actuator/health` is UP,
and fails if the new version did not take.

Do not upload a plain source zip (`git archive`): the Dockerfile only copies a
prebuilt `app.jar`, so such a deploy fails at once. Building with Maven on the
instance used to stall it for 14 minutes and take production down.

Flyway migrations run when the new version starts; check the log for
"Successfully applied" after a deploy that adds one.
