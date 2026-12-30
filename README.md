# ProPlanning API

Backend de ProPlanning : Spring Boot 4, Java 17, PostgreSQL. Le front est dans le projet `ProPlanning` ; le contrat d'API est décrit dans son fichier `docs/api.md`.

## Développer

```bash
./mvnw spring-boot:test-run   # http://localhost:8080
./mvnw test
```

Rien d'autre à installer : un PostgreSQL embarqué démarre sur le port 5433 et garde ses données dans `.data/`. Supprimez ce dossier pour repartir de zéro.

Comptes de démonstration, mot de passe `demo` : `responsable@demo.fr`, `camille@demo.fr`. Les e-mails, dont les liens d'invitation, s'affichent dans la console.

Dans le projet front, lancez ensuite `npm run start:api`.

## Production

```bash
./mvnw package
java -jar target/proplanning-api-0.0.1-SNAPSHOT.jar
```

PostgreSQL 14 ou plus récent. Les tables sont créées au démarrage par Flyway ; l'extension `btree_gist` est nécessaire.

| Variable | Rôle |
| --- | --- |
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | Base de données |
| `FRONT_URL` | Adresse du front, utilisée dans les liens d'invitation |
| `SPRING_MAIL_HOST`, `SPRING_MAIL_PORT`, `SPRING_MAIL_USERNAME`, `SPRING_MAIL_PASSWORD` | SMTP. Sans hôte, aucun e-mail n'est envoyé |
| `MAIL_FROM` | Expéditeur des e-mails |
| `APP_ZONE` | Fuseau horaire, `Europe/Paris` par défaut |

Le front et l'API doivent être servis sous le même domaine, avec `/api` dirigé vers ce serveur.

## Organisation

- `db/migration` : schéma SQL, issu du MCD
- `auth`, `security` : comptes, invitations, sessions, droits
- `directory` : salariés, types, sites
- `planning`, `mission`, `mail`

L'accès aux données est en SQL direct (`JdbcClient`), sans JPA. Chaque requête filtre sur l'entreprise de l'utilisateur connecté, et la base refuse tout lien entre deux entreprises ainsi que les créneaux qui se chevauchent.
