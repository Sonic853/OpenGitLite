package com.Sonic853.OpenGit.activities;

import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.preference.PreferenceManager;
import androidx.appcompat.widget.Toolbar;
import android.util.Log;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ImageView;
import android.widget.ListAdapter;
import android.widget.ListView;
import android.widget.TextView;
import com.Sonic853.OpenGit.R;
import com.Sonic853.OpenGit.adapters.DiffAdapter;
import com.Sonic853.OpenGit.data.Project;
import com.Sonic853.OpenGit.database.ProjectsDataSource;
import com.Sonic853.OpenGit.utils.CommitAvatar;
import com.Sonic853.OpenGit.utils.GitUtils;
import java.io.IOException;
import java.util.List;
import org.eclipse.jgit.diff.DiffEntry;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevWalk;

public class CommitActivity extends UpdatableActivity {
    private RevCommit mCommit;
    private Project mProject;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_commit);
        Toolbar toolbar = (Toolbar) findViewById(R.id.action_bar);
        setSupportActionBar(toolbar);
        String id = getIntent().getStringExtra("id");
        String commit = getIntent().getStringExtra("commit");
        ProjectsDataSource datasource = new ProjectsDataSource(this);
        datasource.open();
        this.mProject = datasource.getProject(id);
        datasource.close();
        final ListView listDiff = (ListView) findViewById(R.id.list_differences);
        try (Repository repository = GitUtils.getRepository(this.mProject);
             RevWalk walk = new RevWalk(repository)) {
            this.mCommit = walk.parseCommit(repository.resolve(commit));
            List<DiffEntry> diffList = GitUtils.getDiffList(repository, this.mCommit, walk);
            listDiff.setAdapter((ListAdapter) new DiffAdapter(this, diffList));
        } catch (IOException e) {
            Log.e("Pocket Git", "", e);
            finish();
            return;
        }
        ((TextView) findViewById(R.id.text_commit)).setText(this.mCommit.getName().substring(0, 8));
        ((TextView) findViewById(R.id.text_message_short)).setText(this.mCommit.getShortMessage());
        ((TextView) findViewById(R.id.text_author)).setText(getString(R.string.commit_author_identity,
                mCommit.getAuthorIdent().getName(), mCommit.getAuthorIdent().getEmailAddress()));
        ((TextView) findViewById(R.id.text_message_complete)).setText(this.mCommit.getFullMessage());
        ((TextView) findViewById(R.id.text_date)).setText(GitUtils.formatDate(this.mCommit.getCommitTime()));
        listDiff.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id2) {
                try (Repository repository2 = GitUtils.getRepository(CommitActivity.this.mProject)) {
                    DiffEntry entry = (DiffEntry) listDiff.getAdapter().getItem(position);
                    String diffMessage = GitUtils.getDiffText(repository2, entry);
                    Intent intent = new Intent(CommitActivity.this, DiffActivity.class);
                    intent.putExtra("diff", diffMessage);
                    CommitActivity.this.startActivity(intent);
                } catch (IOException e2) {
                    Log.e("Pocket Git", "", e2);
                }
            }
        });
        SharedPreferences preferences = PreferenceManager.getDefaultSharedPreferences(this);
        if (preferences.getBoolean("pref_gravatar", true)) {
            ImageView photo = findViewById(R.id.image_photo);
            CommitAvatar.load(photo, mCommit.getAuthorIdent().getEmailAddress(), 0);
        }
        getSupportActionBar().setDisplayHomeAsUpEnabled(true);
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        MenuInflater inflater = getMenuInflater();
        inflater.inflate(R.menu.commit_activity_actions, menu);
        return super.onCreateOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == R.id.action_checkout) {
            Intent intent = new Intent();
            intent.putExtra("commit", this.mCommit.getName());
            setResult(1, intent);
            finish();
        }
        if (item.getItemId() == android.R.id.home) {
            finish();
        }
        return super.onOptionsItemSelected(item);
    }
}
