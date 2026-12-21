-- Reservations fictives pour la demonstration (profil demo uniquement).
INSERT INTO reservations (user_email, room_id, date, time_slot)
SELECT 'demo@smartcampus.ma', r.id, CURRENT_DATE, '10:00-12:00'
FROM rooms r WHERE r.name = 'Salle Informatique B1'
  AND NOT EXISTS (SELECT 1 FROM reservations x WHERE x.room_id = r.id AND x.date = CURRENT_DATE AND x.time_slot = '10:00-12:00');

INSERT INTO reservations (user_email, room_id, date, time_slot)
SELECT 'demo@smartcampus.ma', r.id, CURRENT_DATE, '14:00-16:00'
FROM rooms r WHERE r.name = 'Amphi A'
  AND NOT EXISTS (SELECT 1 FROM reservations x WHERE x.room_id = r.id AND x.date = CURRENT_DATE AND x.time_slot = '14:00-16:00');

INSERT INTO reservations (user_email, room_id, date, time_slot)
SELECT 'autre.etudiant@smartcampus.ma', r.id, DATEADD('DAY', 1, CURRENT_DATE), '10:00-12:00'
FROM rooms r WHERE r.name = 'Labo Réseau C2'
  AND NOT EXISTS (SELECT 1 FROM reservations x WHERE x.room_id = r.id AND x.date = DATEADD('DAY', 1, CURRENT_DATE) AND x.time_slot = '10:00-12:00');

INSERT INTO reservations (user_email, room_id, date, time_slot)
SELECT 'demo@smartcampus.ma', r.id, DATEADD('DAY', 1, CURRENT_DATE), '16:00-18:00'
FROM rooms r WHERE r.name = 'Salle Informatique B1'
  AND NOT EXISTS (SELECT 1 FROM reservations x WHERE x.room_id = r.id AND x.date = DATEADD('DAY', 1, CURRENT_DATE) AND x.time_slot = '16:00-18:00');
