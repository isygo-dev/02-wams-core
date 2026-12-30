# Exploitation du stockage DMS

## Choisir le backend

`app.dms.local-storage` sélectionne le backend par défaut des nouveaux documents. Il doit être explicitement configuré :

| Valeur | Backend | Emplacement et comportement |
|---|---|---|
| `true` | Local | Fichiers sous `app.upload.directory/<tenant>/<path>/<code>.<extension>`. Les liens directs SMS ne sont pas utilisés. |
| `false` | SMS | Fichiers et opérations de stockage sont délégués au service SMS. Les appels de stockage échouent si SMS est indisponible ; le DMS ne simule pas de réussite. |

Le backend est aussi enregistré sur les documents créés depuis l’ajout de cette métadonnée (`storage_backend`). Les opérations de lecture et suppression utilisent cette valeur lorsqu’elle existe, permettant à un déploiement de contenir des documents locaux et SMS. Pour les anciennes lignes où elle est absente, le DMS retombe sur `app.dms.local-storage` : **ne pas modifier ce réglage avant d’avoir identifié et migré les documents historiques concernés**, sous peine de pointer vers le mauvais backend.

## Compatibilité des clés existantes

- Documents SMS historiques sans `storage_object_name` : la clé est formée avec le chemin relatif persisté et le nom de fichier d’origine. Lors du renommage d’un tel document, le DMS conserve d’abord l’ancien nom dans `storage_object_name`.
- Documents locaux : le nom physique reste le code du document, suivi de son extension (`code.extension`), indépendamment du nom affiché.
- Nouveaux uploads proxifiés vers SMS : le nom d’objet SMS est celui du fichier d’origine.
- Nouveaux uploads directs vers SMS : le nom d’objet est le code généré et son extension, choisi avant la création de l’URL PUT.
- Un renommage ne déplace ni ne renomme l’objet physique ; il modifie uniquement le nom affiché.

Les documents SMS déjà renommés par une ancienne version, avant que la clé physique soit mémorisée, peuvent avoir perdu leur ancien nom d’objet dans les métadonnées DMS. Ces clés ne peuvent pas toujours être reconstruites automatiquement : comparer l’inventaire SMS et les métadonnées, puis restaurer explicitement le nom d’objet avant la mise à niveau ou le basculement de backend.

Les nouveaux champs de stockage sont nullable pour permettre la lecture des données historiques. Le module DMS ne contient pas actuellement de script SQL versionné qui les ajoute ou les renseigne. En environnement où `spring.jpa.hibernate.ddl-auto` n’est pas `update`, préparer et appliquer la migration de schéma par le processus de déploiement avant de publier la version applicative. Avant de basculer le backend global, backfiller `storage_backend` pour les documents historiques (et `storage_object_name` pour préserver leur clé actuelle), avec une sauvegarde et une vérification d’échantillons locaux/SMS.

## URLs pré-signées et transfert direct

| Propriété | Valeur de repli dans le code | Configuration d’exemple | Effet |
|---|---:|---:|---|
| `app.dms.presigned-url.enabled` | `false` | `true` | Autorise l’endpoint de lien GET pour un document SMS. Un document local continue d’utiliser le téléchargement proxifié. |
| `app.dms.presigned-url.expiration-seconds` | `7200` | `7200` | Durée du lien GET ; doit être comprise entre 1 et la limite déclarée par SMS. |
| `app.dms.presigned-upload.enabled` | `false` | `false` | Active l’initialisation d’upload direct PUT/multipart. La vue UI ne l’utilise que si le stockage local est désactivé. |
| `app.dms.presigned-upload.expiration-seconds` | `900` | `900` | Durée des URLs PUT/parties ; bornée par les limites SMS. |
| `app.dms.presigned-upload.session-expiration-seconds` | `1800` | `1800` | Durée maximale de la session DMS, supérieure ou égale à l’expiration de l’URL. |
| `app.dms.presigned-upload.multipart-threshold-bytes` | `52428800` | `52428800` | À partir de cette taille, l’initialisation utilise multipart. |
| `app.dms.presigned-upload.multipart-part-size-bytes` | `10485760` | `10485760` | Taille demandée pour chaque partie multipart ; les parties non finales doivent respecter le minimum multipart imposé par le protocole SMS. |
| `app.dms.presigned-upload.max-file-size-bytes` | `5368709120` | `5368709120` | Limite de taille du transfert direct. |

Une URL pré-signée est un jeton porteur temporaire : ne pas la journaliser, la conserver ou la transmettre à un tiers. L’accès direct GET est fait par le navigateur au stockage SMS. Avant activation, vérifier l’origine autorisée côté fournisseur, la méthode GET/PUT, les en-têtes requis par les URLs signées et la politique d’expiration.

Pour multipart dans un navigateur, la configuration CORS SMS doit autoriser les méthodes nécessaires (au minimum `PUT`, et toute méthode de contrôle éventuellement utilisée par le fournisseur), accepter les en-têtes signés, et **exposer `ETag`** afin que le client puisse finaliser la liste des parties. Valider aussi les réponses OPTIONS/preflight depuis chaque origine réelle de l’UI. L’upload direct reste désactivé tant que ce parcours n’a pas été vérifié avec le fournisseur.

Les sessions directes sont persistées dans `T_LINKED_FILE_UPLOAD_SESSION`. Un nettoyage planifié traite les sessions échues ; son délai est configurable via `app.dms.presigned-upload.cleanup-delay-ms` (repli `600000` ms). Le nettoyage SMS dépend de la capacité du fournisseur à annuler multipart et supprimer les objets incomplets.

## Indisponibilité et erreurs

- En mode SMS, les opérations qui nécessitent SMS répondent en erreur si l’appel distant échoue ; elles ne publient pas de métadonnée d’upload comme succès.
- Le contrôleur traduit les erreurs du fournisseur Feign et `DmsStorageUnavailableException` en HTTP 503.
- Les requêtes invalides et métadonnées d’upload hors limites sont rejetées avec HTTP 400 ; un document non trouvé dans le tenant courant renvoie HTTP 404.
- L’upload multipart proxifié reste disponible. L’upload direct est une voie optionnelle, distincte, qui ne s’applique pas au stockage local.

## Configuration et contrôles avant déploiement

La configuration `document-service.yml` du dépôt définit actuellement un exemple SMS (`local-storage: false`), active les URLs GET avec une durée de 7200 secondes, et laisse l’upload direct désactivé. Les valeurs d’accès/signature fournies par environnement doivent rester des secrets externes au fichier versionné.

Avant déploiement, vérifier :

1. Le schéma contient les champs de backend/objet sur la table de documents ainsi que la table et les colonnes de session d’upload.
2. Les documents historiques sans métadonnées de stockage ont été inventoriés et restent accessibles avec le backend configuré.
3. Le service SMS est joignable depuis DMS et accepte les opérations de stockage attendues.
4. Les téléchargements locaux/SMS, renommages, suppressions et liens GET expirés sont vérifiés avec des documents de test, y compris depuis deux tenants.
5. Si l’upload direct est activé, PUT simple et multipart sont validés dans un navigateur : preflight CORS, progression, réception ETag, finalisation, annulation et expiration de session.
6. Le build et les tests existants des modules DMS, ainsi que les vérifications manuelles ci-dessus, sont exécutés dans le pipeline/environnement de validation. Aucun test automatisé supplémentaire n’est requis par ce changement.
