pipeline {
    agent any

    tools {
        maven 'Maven'
    }

    stages {
        stage('Checkout') {
            steps {
                checkout scm
            }
        }

        stage('Build') {
            steps {
                sh 'mvn -B clean compile'
            }
        }

        stage('Test') {
            steps {
                sh 'mvn -B test'
            }
        }

        stage('Package') {
            steps {
                sh 'mvn -B package -DskipTests'
                sh 'ls -lh target/*.jar'
                archiveArtifacts artifacts: 'target/*.jar', fingerprint: true
            }
        }

        stage('Infrastructure') {
            steps {
                dir('infra/ansible/terraform') {
                    sh 'terraform init -input=false'
                    sh 'terraform validate'
                    sh 'terraform apply -auto-approve -input=false'
                    sh 'mkdir -p ../inventaire && terraform output -raw inventaire > ../inventaire/hosts.ini'
                }
            }
        }

        stage('Configuration') {
            steps {
                dir('infra/ansible') {
                    withCredentials([
                        sshUserPrivateKey(
                            credentialsId: 'smartcampus-ssh',
                            keyFileVariable: 'ANSIBLE_PRIVATE_KEY_FILE',
                            usernameVariable: 'ANSIBLE_REMOTE_USER'
                        ),
                        file(
                            credentialsId: 'vault-pass',
                            variable: 'ANSIBLE_VAULT_PASSWORD_FILE'
                        )
                    ]) {
                        sh 'ansible-playbook site.yml --syntax-check'
                        sh 'ansible-lint site.yml'
                        sh 'ansible-playbook site.yml'
                    }
                }
            }
        }
    }

    post {
        failure {
            echo 'Échec : lire le journal du stage en erreur'
        }
    }

}
