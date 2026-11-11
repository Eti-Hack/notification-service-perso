# Notification Service

![CI](https://github.com/Eti-Hack/notification-service-perso/actions/workflows/devsecops.yml/badge.svg)

Microservice **Notification** de la plateforme bancaire numérique (neobank).
Service **piloté par les événements Kafka** : il consomme les événements publiés par les
autres services (paiement, fraude, carte, crédit, identité) et envoie les notifications
correspondantes (email / SMS / push).

> Partie du projet DevSecOps — architecture microservices : Spring Boot · PostgreSQL · Kafka · Docker · CI/CD DevSecOps.

---

## 1. Rôle du service

Le service informe l'utilisateur lors des événements clés de sa vie bancaire. Il est **consommateur
final** dans l'architecture : il réagit aux événements, ne fait aucun appel bloquant, et ne publie
aucun événement métier. Ainsi, une panne du service Notification ne bloque jamais un virement
(**dégradation gracieuse**).

- **Base de données dédiée** : `notification_db` (principe *database per service*).
- **Seule API publique** : `GET /notifications/{userId}` (historique).
- **Règle de sécurité** : aucune donnée sensible en clair dans un message sortant
  (pas de solde, de montant exact, ni de numéro de carte).

## 2. Événements consommés

| Topic Kafka            | Action                                        |
|------------------------|-----------------------------------------------|
| `payment.completed`    | Confirmer le paiement                         |
| `payment.failed`       | Notifier l'échec du paiement                  |
| `fraud.detected`       | Alerter d'une activité suspecte               |
| `card.blocked`         | Alerter du blocage de carte (SMS)             |
| `loan.approved`        | Notifier l'approbation du crédit              |
| `loan.rejected`        | Notifier le rejet du crédit                   |
| `user.registered`      | Message de bienvenue                          |
| `notification.requested` | Point d'entrée générique de notification    |

**Résilience** : chaque message en échec est réessayé (retry avec backoff), puis publié sur un
**dead-letter topic** `<topic>.dlt` pour investigation manuelle.

## 3. Stack technique

| Élément       | Choix                                   |
|---------------|-----------------------------------------|
| Langage       | Java 21 (Temurin LTS)                   |
| Framework     | Spring Boot 3.4.2                       |
| Build         | Maven                                   |
| Persistance   | PostgreSQL 16                           |
| Messagerie    | Apache Kafka (KRaft)                    |
| Migrations    | Flyway                                  |
| Conteneur     | Docker (multi-stage) + healthcheck      |
| Tests         | JUnit 5, Mockito, Testcontainers        |

## 4. Démarrage rapide (local)

Prérequis : **Docker Desktop**, **JDK 21**, **Maven**.

```bash
# 1. Démarrer l'infrastructure (PostgreSQL, Kafka, UI Kafka) + le service
docker compose up -d --build

# 2. Vérifier l'état
docker ps                                   # notif-service doit passer "healthy"
curl http://localhost:8084/actuator/health  # -> {"status":"UP"}
```

Pour lancer uniquement l'infra et exécuter l'application depuis le code :

```bash
docker compose up -d postgres kafka kafka-ui
./mvnw spring-boot:run
```

**Ports** : app `8084` · PostgreSQL `5432` · Kafka `29092` (hôte) · UI Kafka `8085`.

### Image Docker publiée

L'image est publiée sur Docker Hub : **[`et1enne/notification-service`](https://hub.docker.com/r/et1enne/notification-service)**.

```bash
# Récupérer la dernière image
docker pull et1enne/notification-service:latest

# La lancer (nécessite PostgreSQL et Kafka accessibles — voir docker-compose)
docker run -p 8084:8084 \
  -e DB_URL=jdbc:postgresql://<host>:5432/notification_db \
  -e DB_USER=notif -e DB_PASSWORD=notif_pass \
  -e KAFKA_BOOTSTRAP=<host>:29092 \
  et1enne/notification-service:latest
```

Tags disponibles : `latest` (dernière version de `main`) et `<sha>` (traçabilité par commit).
L'image est construite et poussée automatiquement par le job `publish-image` du pipeline, après
succès des tests et des scans de sécurité.

### Configuration (variables d'environnement)

Le service ne contient **ni base ni broker** : il s'y connecte. Ces variables indiquent où les trouver
(valeurs par défaut adaptées au `docker-compose`). **En production, `DB_PASSWORD` doit venir d'un
secret** (Kubernetes Secret / AWS Secrets Manager), jamais en clair.

| Variable          | Rôle                                  | Exemple / défaut                                     |
|-------------------|---------------------------------------|------------------------------------------------------|
| `DB_URL`          | URL JDBC de PostgreSQL                 | `jdbc:postgresql://postgres:5432/notification_db`    |
| `DB_USER`         | Utilisateur de la base                 | `notif`                                              |
| `DB_PASSWORD`     | Mot de passe (→ **secret** en prod)    | `notif_pass`                                         |
| `KAFKA_BOOTSTRAP` | Adresse du broker Kafka                | `kafka:9092`                                         |

Le schéma de la base est créé automatiquement au démarrage par **Flyway** — aucune action manuelle.

### Démo rapide (sans le code source)

Pour montrer le service à quelqu'un qui a seulement **Docker**, un fichier `docker-compose.demo.yml`
est fourni : il tire l'image depuis Docker Hub et démarre PostgreSQL + Kafka + l'UI Kafka. Une seule
commande, aucune compilation :

```bash
docker compose -f docker-compose.demo.yml up -d
# puis : http://localhost:8085 (publier un événement) et http://localhost:8084/notifications/user-42
```

> Ce fichier est une **commodité de démo** (il référence une image Docker Hub personnelle). Il n'est
> **pas** destiné à l'intégration : le pipeline d'équipe reconstruit l'image depuis le `Dockerfile` et
> la pousse vers le registre de l'organisation.

## 5. Tester

```bash
./mvnw test      # tests unitaires (Surefire) — sans Docker
./mvnw verify    # unitaires + intégration Testcontainers (Failsafe) — Docker requis
```

Test manuel de bout en bout (via l'UI Kafka sur http://localhost:8085) :

1. Publier sur `payment.completed` :
   ```json
   { "paymentId": "pay-001", "userId": "user-42", "status": "COMPLETED" }
   ```
2. Logs : « Événement reçu » → « Notification ENVOYÉE ».
3. `GET http://localhost:8084/notifications/user-42` → la notification en JSON.

Test de résilience : publier un message **invalide** sur `payment.completed` → le service réessaie,
puis le topic `payment.completed.dlt` apparaît avec le message raté.

## 6. Pipeline CI/CD — DevSecOps

Défini dans `.github/workflows/devsecops.yml`, déclenché à chaque push / pull request.
Les jobs suivent le principe **shift-left** (contrôles rapides d'abord) :

| Job            | Outil                | Rôle                                               |
|----------------|----------------------|----------------------------------------------------|
| `secrets-scan` | Gitleaks             | Détection de secrets                               |
| `sast`         | Semgrep              | Analyse statique du code (SAST)                    |
| `build-test`   | Maven + Testcontainers | Build + tests unitaires et d'intégration + SBOM |
| `sca`          | Trivy (fs)           | Vulnérabilités des dépendances (SCA)              |
| `image-scan`   | Trivy (image)        | Vulnérabilités de l'image Docker                   |
| `dast`         | OWASP ZAP            | Test de l'application en marche (DAST)             |
| `publish-image`| Docker Buildx        | Publication de l'image (sur `main`, après scans)   |

**Durcissement** : toutes les actions GitHub sont **épinglées par SHA de commit** (sécurité de la
chaîne d'approvisionnement), et le `GITHUB_TOKEN` est en **moindre privilège** (`contents: read`).
En local, un hook **pre-commit** (Gitleaks) bloque tout secret avant un commit.

## 7. Structure du projet

```
src/main/java/com/example/notificationservice
├── domain      # Channel, NotificationStatus, Notification
├── repository  # NotificationRepository
├── service     # NotificationService (persistance + envoi)
├── event       # records des événements consommés
├── listener    # @KafkaListener par famille d'événements
├── config      # KafkaErrorHandlingConfig (retry + dead-letter topic)
└── api         # NotificationController (GET /notifications/{userId})

src/main/resources/db/migration   # scripts Flyway
.github/workflows/devsecops.yml   # pipeline CI/CD DevSecOps
Dockerfile · docker-compose.yml   # conteneurisation
```
### Pipeline Jenkins (pour l'équipe)

Un fichier `Jenkinsfile` équivalent est fourni à la racine du dépôt, en syntaxe déclarative,
pour l'intégration au **pipeline Jenkins de l'équipe** (cf. System Design). Il reprend les mêmes
étapes : Gitleaks, Semgrep (SAST), build + tests, Trivy (SCA + image), OWASP ZAP (DAST).

> La CI **GitHub Actions** ci-dessus est la CI de ce dépôt (validation continue). Le **Jenkinsfile**
> est le pipeline cible côté projet ; il construit et scanne l'image mais ne la publie pas (la
> publication vers le registre de l'organisation est gérée par l'infrastructure d'équipe).
