# StackOverflow

[![CI](https://github.com/viniciuss-mendes/StackOverFlow/actions/workflows/ci.yml/badge.svg)](https://github.com/viniciuss-mendes/StackOverFlow/actions/workflows/ci.yml)

A question-and-answer forum in Java 17, for the browser and for the terminal, with its own storage
engine instead of a database. The **transactions**, the **B+ tree**, the **extendible hash** and the
**ranked text search** are part of this repository, with no dependencies. The web version uses Spring
Boot on top of the same rules and the same files.

**[See a read-only copy](https://viniciuss-mendes.github.io/StackOverFlow/)**, or go straight to the
[tree that grows step by step](https://viniciuss-mendes.github.io/StackOverFlow/motor/laboratorio.html).
The interface is in Portuguese.

![A question with its votes, comments and answers](docs/question.png)

<details>
<summary>The B+ tree lab, and what the files look like inside</summary>

![A B+ tree after a split, with the nodes that changed and the path of the search](docs/lab.png)

![A search in the text index, node by node](docs/engine.png)

</details>

## What it does

- Ask, answer and comment, with Markdown and a preview
- Vote, change the vote or take it back, and accept the answer that solved the question
- Earn reputation from votes and accepted answers
- Search questions and answers by relevance, ignoring case, accents and plurals, and filter by keyword:
  `[java] ordenar lista`
- Browse by person, by keyword, or only what nobody has answered
- Look inside the engine: the nodes that a search reads, the way from an id to a byte of the file, and a
  lab where you insert and remove keys and see the tree split and merge
- Light and dark themes, and pages that work without any script

In the terminal, it looks like this:

```text
Busca (para filtrar por palavra-chave, use colchetes: [java]): [java] ordenar lista
  1) Como ordenar uma lista? [nota 1]
     java, colecoes
Abrir a pergunta (0 para voltar): 1

--------------------------------------------------
Como ordenar uma lista?
Por Ana em 02/01/2026 03:04 | nota 1
Palavras-chave: java, colecoes
--------------------------------------------------
RESPOSTAS

1) [aceita] Use List.sort.
Por Bruno em 02/01/2026 03:10 | nota 0
    > Funcionou! (Ana, 02/01/2026 03:12)
```

## Running it

You need a JDK, version 17 or later. Gradle is downloaded by the wrapper.

**In the browser**, with sample questions:

```bash
./gradlew :web:bootRun --args="--forum.demo=true"
```

Open <http://localhost:8080> and sign in as `ana@example.com`, `bruno@example.com` or
`carla@example.com`, all with the password `demo-1234`. The samples only go into an empty forum. Leave
`--args` out to start without them.

**In the terminal:**

```bash
./gradlew :cli:installDist
./cli/build/install/stackoverflow-cli/bin/stackoverflow-cli
```

On Windows, use `gradlew.bat` and `stackoverflow-cli.bat`. Both versions keep the data in a `data`
folder in the current directory, so they can share it, one at a time. To use another folder, pass it as
the first argument in the terminal, or as `--forum.data=<folder>` in the web version.

Run all the tests with `./gradlew test`.

## How it is built

```mermaid
flowchart TD
    web["web: pages, with Spring Boot"] --> service["service: rules, permissions, passwords"]
    cli["cli: menus and input"] --> service
    service --> data["data: records and the indexes that find them"]
    data --> storage["storage: files, B+ tree, hash, inverted index"]
    service --> domain["domain: immutable records"]
    data --> domain
```

Each layer only knows the ones below it, and `storage` knows nothing about forums. The build has three
modules: `core`, with everything from `service` down and no dependencies, and the two interfaces,
`cli` and `web`.

```text
core/  forum.domain    users, questions, answers, comments and votes
       forum.service   rules, permissions and passwords
       forum.data      the records and the indexes that find them
       forum.storage   transactions, B+ tree, extendible hash and text index
cli/   forum.cli       menus for the terminal
web/   forum.web       pages, with Spring Boot, Spring Security and Thymeleaf
```

| To find | Structure | Why |
| --- | --- | --- |
| A record by id | Extendible hash | Reads one directory entry and one bucket, and grows one bucket at a time |
| A user by email, the answers to a question, someone's vote | B+ tree that accepts repeated keys | One key leads to many records, which sit next to each other in linked leaves |
| Questions by keyword or by text | Inverted index, with its terms in a B+ tree | Each term has its own list of ids and weights, which BM25 turns into a ranking |

### Transactions

One vote changes a vote, a score, the reputation of the author and their indexes: several files. Either
all of them change, or none.

1. A transaction keeps its changes in memory, in pages of 4 KB.
2. To commit, the new pages go to a **write-ahead log**, with a checksum, and the program waits for the
   disk to confirm. From then on the transaction happened.
3. Only then do the files change. Once the log passes 4 MB, the files are forced to the disk and the log
   is emptied.

After a crash, the next start repeats the transactions that are complete in the log and ignores one that
was cut short.

### Security

- Passwords are stored as PBKDF2-HMAC-SHA-256 hashes with a random salt and 600,000 iterations, and
  are not shown while typed in a real terminal.
- Only the author can change or archive a post. The service layer checks this, not the menus.
- Control characters are removed from what people write, so a post cannot send commands to the
  terminal of whoever reads it.
- The pages run no scripts, and a Content Security Policy blocks any that a post might try to add. HTML
  in a post is shown as text, links only go to web and email addresses, and forms carry a token so that
  other sites cannot submit them.
- After five wrong passwords, an address waits five minutes to try that account again. Changing the
  password ends the other sessions.
- A file lock stops two copies of the program from writing to the same data.

### Tests

- **Power loss:** a simulated disk stops at every single write of a session with 13 operations, and loses
  any part of what was not confirmed. After each one, every record is compared with every index, and the
  forum must be exactly as it was before or after the operation. Another test kills a real process.
- **Storage:** thousands of random operations are compared with the Java collections that should give the
  same result, including after the files are reopened.
- **Old files:** a folder written by the previous version is opened and converted.
- **Interfaces:** whole sessions are typed into the menus, and requests go through the whole web
  application.

CI runs everything on Linux and Windows.

## Limitations

- It is meant to run on your own computer. The web version only accepts connections from it, because it
  has no HTTPS.
- The password protects the interface, not the files: whoever can open the data folder can read the
  posts.
- One transaction runs at a time, and readers wait for it.
- The search knows the common plurals of Portuguese, but not verb forms or typing mistakes.
- There is no password recovery, because the program does not send email.
- Space left by records that moved is not reused.

## History and credits

**Current version (2026):** [Vinicius Silva Mendes](https://github.com/viniciuss-mendes), who rewrote the
program from scratch, storage structures included, and added the web interface.

**Original version:** a group assignment in a college course on data structures for files. Its code
credits **Lucas Bottrel Lopes de Moura** as author of the entity classes and **Prof. Marcos Kutova** for
the B+ tree, extendible hash and inverted list. It is still in the
[first commits](https://github.com/viniciuss-mendes/StackOverFlow/tree/3762113).

The rewrite fixed, among others, these problems of the original:

| Original | Now |
| --- | --- |
| Passwords in plain text | Salted hashes |
| A negative vote on a question added a point | It takes one |
| Archiving could change a different question | The chosen one is archived |
| Searching with two keywords crashed | Returns the questions that have both |
| A letter typed in a menu ended the program | It asks again |
| On Windows, pausing on a screen broke the next sign-in | All input is read in one way |

## License

The current code is under the [MIT License](LICENSE). The license does not cover the original code in
the older commits.
