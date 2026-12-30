CREATE EXTENSION IF NOT EXISTS btree_gist;

CREATE TABLE entreprise (
    id_entreprise uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    nom           text NOT NULL,
    siret         text UNIQUE,
    adresse       text,
    telephone     text
);

-- Les clés étrangères composées (id, id_entreprise) empêchent, dans la base elle-même,
-- de relier des données de deux entreprises différentes.
CREATE TABLE type_salarie (
    id_type       uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    id_entreprise uuid NOT NULL REFERENCES entreprise,
    libelle       text NOT NULL,
    UNIQUE (id_type, id_entreprise)
);
CREATE UNIQUE INDEX type_salarie_libelle ON type_salarie (id_entreprise, lower(libelle));

CREATE TABLE salarie (
    id_salarie    uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    id_entreprise uuid NOT NULL REFERENCES entreprise,
    id_type       uuid,
    nom           text NOT NULL,
    prenom        text NOT NULL,
    email         text NOT NULL,
    telephone     text NOT NULL DEFAULT '',
    adresse       text,
    archive       boolean NOT NULL DEFAULT false,
    UNIQUE (id_salarie, id_entreprise),
    FOREIGN KEY (id_type, id_entreprise) REFERENCES type_salarie (id_type, id_entreprise),
    -- Un type peut être supprimé quand seuls des salariés archivés l'utilisaient.
    CHECK (archive OR id_type IS NOT NULL)
);
CREATE INDEX ON salarie (id_entreprise);

CREATE TABLE utilisateur (
    id_utilisateur    uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    id_entreprise     uuid NOT NULL REFERENCES entreprise,
    id_salarie        uuid UNIQUE,
    nom               text NOT NULL,
    prenom            text NOT NULL,
    email             text NOT NULL UNIQUE CHECK (email = lower(email)),
    -- NULL tant que l'invitation n'a pas été acceptée.
    mot_de_passe_hash text,
    role              text NOT NULL CHECK (role IN ('MANAGER', 'EMPLOYEE')),
    invitation_hash   text UNIQUE,
    invitation_expire timestamptz,
    FOREIGN KEY (id_salarie, id_entreprise) REFERENCES salarie (id_salarie, id_entreprise),
    CHECK ((role = 'EMPLOYEE') = (id_salarie IS NOT NULL))
);

-- Table technique : seule l'empreinte du jeton est conservée.
CREATE TABLE session_connexion (
    jeton_hash     text PRIMARY KEY,
    id_utilisateur uuid NOT NULL REFERENCES utilisateur ON DELETE CASCADE,
    expire_le      timestamptz NOT NULL
);
CREATE INDEX ON session_connexion (id_utilisateur);

CREATE TABLE site (
    id_site       uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    id_entreprise uuid NOT NULL REFERENCES entreprise,
    nom           text NOT NULL,
    adresse       text NOT NULL DEFAULT '',
    telephone     text,
    couleur       text NOT NULL CHECK (couleur ~ '^#[0-9a-fA-F]{6}$'),
    archive       boolean NOT NULL DEFAULT false,
    UNIQUE (id_site, id_entreprise)
);
CREATE INDEX ON site (id_entreprise);

CREATE TABLE creneau (
    id_creneau    uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    id_entreprise uuid NOT NULL,
    id_salarie    uuid NOT NULL,
    id_site       uuid NOT NULL,
    date          date NOT NULL,
    heure_debut   time NOT NULL,
    heure_fin     time NOT NULL,
    note          text NOT NULL DEFAULT '',
    -- Une fin avant le début signifie que le créneau se termine le lendemain.
    periode       tsrange NOT NULL GENERATED ALWAYS AS (
        tsrange(date + heure_debut,
                date + heure_fin + CASE WHEN heure_fin < heure_debut THEN interval '1 day' ELSE interval '0' END)
    ) STORED,
    CHECK (heure_debut <> heure_fin),
    FOREIGN KEY (id_salarie, id_entreprise) REFERENCES salarie (id_salarie, id_entreprise),
    FOREIGN KEY (id_site, id_entreprise) REFERENCES site (id_site, id_entreprise),
    CONSTRAINT creneau_sans_chevauchement EXCLUDE USING gist (id_salarie WITH =, periode WITH &&)
);
CREATE INDEX ON creneau (id_entreprise, date);
CREATE INDEX ON creneau (id_site, date);

CREATE TABLE mission (
    id_mission    uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    id_entreprise uuid NOT NULL,
    id_site       uuid NOT NULL,
    date          date NOT NULL,
    heure_debut   time NOT NULL,
    heure_fin     time NOT NULL,
    nb_postes     int NOT NULL CHECK (nb_postes >= 1),
    note          text NOT NULL DEFAULT '',
    statut        text NOT NULL DEFAULT 'OPEN' CHECK (statut IN ('OPEN', 'FILLED', 'CLOSED')),
    CHECK (heure_debut <> heure_fin),
    UNIQUE (id_mission, id_entreprise),
    FOREIGN KEY (id_site, id_entreprise) REFERENCES site (id_site, id_entreprise)
);
CREATE INDEX ON mission (id_entreprise, date);
CREATE INDEX ON mission (id_site);

CREATE TABLE proposition (
    id_mission    uuid NOT NULL,
    id_salarie    uuid NOT NULL,
    id_entreprise uuid NOT NULL,
    statut        text NOT NULL DEFAULT 'PENDING'
        CHECK (statut IN ('PENDING', 'AVAILABLE', 'UNAVAILABLE', 'CONFIRMED', 'NOT_RETAINED')),
    PRIMARY KEY (id_mission, id_salarie),
    FOREIGN KEY (id_mission, id_entreprise) REFERENCES mission (id_mission, id_entreprise),
    FOREIGN KEY (id_salarie, id_entreprise) REFERENCES salarie (id_salarie, id_entreprise)
);
CREATE INDEX ON proposition (id_salarie);

CREATE TABLE modele_mail (
    id_modele     uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    id_entreprise uuid NOT NULL REFERENCES entreprise,
    evenement     text NOT NULL CHECK (evenement IN ('PLANNING_CHANGE', 'MISSION_PROPOSAL')),
    objet         text NOT NULL,
    message       text NOT NULL,
    actif         boolean NOT NULL DEFAULT true,
    UNIQUE (id_entreprise, evenement)
);

CREATE TABLE mail_envoye (
    id_mail       uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    id_entreprise uuid NOT NULL REFERENCES entreprise,
    date_envoi    timestamptz NOT NULL DEFAULT now(),
    destinataire  text NOT NULL,
    objet         text NOT NULL,
    message       text NOT NULL
);
CREATE INDEX ON mail_envoye (id_entreprise, date_envoi DESC);
