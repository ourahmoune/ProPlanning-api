INSERT INTO entreprise (id_entreprise, nom) VALUES ('00000000-0000-0000-0000-000000000001', 'Entreprise Démo');

INSERT INTO type_salarie (id_type, id_entreprise, libelle) VALUES
    ('00000000-0000-0000-0001-000000000001', '00000000-0000-0000-0000-000000000001', 'Agent logistique'),
    ('00000000-0000-0000-0001-000000000002', '00000000-0000-0000-0000-000000000001', 'Agent de sécurité');

INSERT INTO site (id_site, id_entreprise, nom, adresse, couleur) VALUES
    ('00000000-0000-0000-0002-000000000001', '00000000-0000-0000-0000-000000000001', 'Entrepôt Nord', '12 rue des Docks, Lille', '#2563eb'),
    ('00000000-0000-0000-0002-000000000002', '00000000-0000-0000-0000-000000000001', 'Siège social', '4 place de la Bourse, Paris', '#b45309');

INSERT INTO salarie (id_salarie, id_entreprise, id_type, prenom, nom, email) VALUES
    ('00000000-0000-0000-0003-000000000001', '00000000-0000-0000-0000-000000000001', '00000000-0000-0000-0001-000000000001', 'Camille', 'Martin', 'camille@demo.fr'),
    ('00000000-0000-0000-0003-000000000002', '00000000-0000-0000-0000-000000000001', '00000000-0000-0000-0001-000000000001', 'Yanis', 'Benali', 'yanis@demo.fr'),
    ('00000000-0000-0000-0003-000000000003', '00000000-0000-0000-0000-000000000001', '00000000-0000-0000-0001-000000000002', 'Sarah', 'Lopez', 'sarah@demo.fr');

INSERT INTO utilisateur (id_entreprise, id_salarie, prenom, nom, email, role)
    SELECT id_entreprise, id_salarie, prenom, nom, email, 'EMPLOYEE' FROM salarie;
INSERT INTO utilisateur (id_entreprise, prenom, nom, email, role)
    VALUES ('00000000-0000-0000-0000-000000000001', 'Alex', 'Durand', 'responsable@demo.fr', 'MANAGER');

-- Semaine en cours et suivante, du lundi au vendredi.
INSERT INTO creneau (id_entreprise, id_salarie, id_site, date, heure_debut, heure_fin)
    SELECT s.id_entreprise, s.id_salarie,
           CASE WHEN s.prenom = 'Sarah' THEN '00000000-0000-0000-0002-000000000002' ELSE '00000000-0000-0000-0002-000000000001' END::uuid,
           date_trunc('week', current_date)::date + j,
           CASE s.prenom WHEN 'Camille' THEN '08:00' WHEN 'Yanis' THEN '14:00' ELSE '22:00' END::time,
           CASE s.prenom WHEN 'Camille' THEN '16:00' WHEN 'Yanis' THEN '22:00' ELSE '06:00' END::time
    FROM salarie s CROSS JOIN unnest(ARRAY[0, 1, 2, 3, 4, 7, 8, 9, 10, 11]) AS j;

INSERT INTO modele_mail (id_entreprise, evenement, objet, message) VALUES
    ('00000000-0000-0000-0000-000000000001', 'PLANNING_CHANGE', 'Votre planning a changé : {{date}}',
     E'Bonjour {{prenom}},\n\n{{changement}} dans votre planning :\n\nSite : {{site}}\nDate : {{date}}\nHoraire : {{horaire}}\n\n{{entreprise}}'),
    ('00000000-0000-0000-0000-000000000001', 'MISSION_PROPOSAL', 'Mission proposée le {{date}}',
     E'Bonjour {{prenom}},\n\nUne mission vous est proposée :\n\nSite : {{site}}\nDate : {{date}}\nHoraire : {{horaire}}\n\n{{entreprise}}');
