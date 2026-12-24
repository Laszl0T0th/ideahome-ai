# Project Development Rules

## Language
- Always use simple, clear English for commit messages.
- Use simple English for pull request titles and descriptions.
- Write project documentation in simple, clear English.

## README
- Update README.md when significant code or feature changes are made.
- Keep feature descriptions, setup instructions and technical details accurate.
- Do not document unfinished features as completed.

## Confidential Files
- Never stage, commit or push audit folders or their contents.
- Never upload docs/audit/ or docs/audit-*/.
- Never upload confidential documents, credentials or secrets.
- Never bypass Git ignore rules.
- Never modify or delete local audit files without explicit approval.

## Git Workflow
- Review all staged files before every commit.
- Check for confidential files before every push.
- Ask for user approval before committing or pushing.
- Never force-push or rewrite Git history without explicit approval.

## Code Quality
- Run relevant tests after code changes.
- Report test results and known issues.
- Avoid unrelated code changes.

## Branch Management
- Create new branches only from branches that contain AGENTS.md and audit ignore rules.
- Keep AGENTS.md and audit ignore rules in every new branch.
- Verify audit protection after creating or switching branches.
- Never remove or bypass security hooks.
- Never use --no-verify to bypass security checks.
- Verify that no confidential audit files exist in commits before pushing.

## Security Hooks
- Keep the pre-commit and pre-push hooks in .githooks/.
- Ensure security hooks are installed and active before committing or pushing.
- Verify hook protection after cloning the repository.

## Developer Environment Privacy
- Never publish, commit or push private developer machine information.
- Never disclose CPU, GPU, RAM, motherboard or storage device details.
- Never disclose hardware models, serial numbers or device identifiers.
- Never disclose hostnames, usernames, IP addresses or MAC addresses.
- Never disclose personal filesystem paths or local system configurations.
- Never publish installed software inventories or private environment variables.
- Never include private machine information in README files, documentation, logs, test reports, benchmarks, screenshots or commit messages.
- Use hardware and system information only locally when necessary for development.
- Use generic or anonymized system specifications in public documentation.
- Review all generated files for private machine information before committing or pushing.
- Never send private machine information to external services without explicit user approval.
