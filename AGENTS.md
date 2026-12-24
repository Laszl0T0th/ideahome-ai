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
